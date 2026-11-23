package org.searlelab.context.io;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.searlelab.context.io.BootstrapLibraryMetadata.Exclusion;
import org.searlelab.context.io.BootstrapLibraryMetadata.Row;
import org.searlelab.context.io.FixedWindowGrid.MassWindow;

import edu.washington.gs.maccoss.encyclopedia.utils.math.RandomGenerator;

final class WindowAwareBootstrapSelection {
	enum Status {
		COMPLETE, NO_COMPLETE_MATCHING_FOR_TARGET_SET, SEARCH_LIMIT_REACHED, TARGET_SEARCH_LIMIT_REACHED
	}

	record Target(Row row, MassWindow window) {
	}

	record Outcome(Status status, List<Target> targets, List<List<Row>> assignments, Map<String, Object> diagnostics) {
	}

	private final BootstrapOptions options;
	private final List<Row> rows;
	private final List<Target> placements;
	private final List<Row> rowsByMz;
	private final EnumMap<Exclusion, Integer> targetExclusions = new EnumMap<>(Exclusion.class);
	private final EnumMap<Exclusion, Integer> entrapmentExclusions = new EnumMap<>(Exclusion.class);
	private final int eligibleTargets;
	private final int eligibleTargetSequences;

	WindowAwareBootstrapSelection(BootstrapOptions options, List<Row> rows, FixedWindowGrid grid) {
		this.options = options;
		this.rows = rows;
		placements = new ArrayList<>(rows.size());
		int eligible = 0;
		Set<String> sequences = new HashSet<>();
		for (Row row : rows) {
			if (row.exclusion() != null) {
				entrapmentExclusions.merge(row.exclusion(), 1, Integer::sum);
			}
			FixedWindowGrid.Placement placement = grid.place(row, options.mode());
			if (placement.exclusion() == null) {
				placements.add(new Target(row, placement.window()));
				eligible++;
				sequences.add(row.sequence());
			} else {
				placements.add(null);
				targetExclusions.merge(placement.exclusion(), 1, Integer::sum);
			}
		}
		eligibleTargets = eligible;
		eligibleTargetSequences = sequences.size();
		rowsByMz = rows.stream().filter(row -> row.exclusion() == null)
				.sorted(Comparator.comparingDouble(Row::mz)).toList();
	}

	Outcome select(int seed) {
		List<Target> targets = new ArrayList<>();
		Set<String> selected = new HashSet<>();
		Set<String> rejected = new HashSet<>();
		Schedule schedule = new Schedule();
		int randomState = 1 + seed;
		int draws = 0;
		int attempts = 0;
		int concurrencyRejections = 0;
		long matchingWork = 0;
		Status status = Status.TARGET_SEARCH_LIMIT_REACHED;
		WindowAwareEntrapmentMatcher.Result matching = null;
		List<List<Row>> assignments = List.of();
		while (attempts < options.maxAssignmentAttempts() && eligibleTargetSequences >= options.peptides()) {
			while (targets.size() < options.peptides() && draws < options.maxTargetDraws()) {
				randomState = RandomGenerator.randomInt(randomState);
				draws++;
				Target candidate = placements.get((int) (Math.abs((long) randomState) % rows.size()));
				if (candidate == null || selected.contains(candidate.row.sequence()) || rejected.contains(candidate.row.sequence())) {
					continue;
				}
				schedule.change(candidate.row, 1);
				if (schedule.peak() > options.maxConcurrentPeptides()) {
					concurrencyRejections++;
					schedule.change(candidate.row, -1);
					continue;
				}
				targets.add(candidate);
				selected.add(candidate.row.sequence());
			}
			if (targets.size() != options.peptides()) {
				break;
			}
			attempts++;
			matching = WindowAwareEntrapmentMatcher.assign(targets, selected, rowsByMz,
					options.entrapmentsPerTarget(), options.maxMatchingWork());
			matchingWork += matching.work();
			if (matching.status() == Status.COMPLETE) {
				status = Status.COMPLETE;
				assignments = matching.assignments();
				break;
			}
			if (matching.status() == Status.SEARCH_LIMIT_REACHED) {
				status = Status.SEARCH_LIMIT_REACHED;
				break;
			}
			if (attempts == options.maxAssignmentAttempts() || draws == options.maxTargetDraws()) {
				break;
			}
			for (int idx = matching.unfilled().size() - 1; idx >= 0; idx--) {
				Target removed = targets.remove((int) matching.unfilled().get(idx));
				schedule.change(removed.row, -1);
				selected.remove(removed.row.sequence());
				rejected.add(removed.row.sequence());
			}
		}

		Map<String, Object> diagnostics = new TreeMap<>();
		diagnostics.put("libraryRows", rows.size());
		diagnostics.put("eligibleTargetRows", eligibleTargets);
		diagnostics.put("eligibleTargetSequences", eligibleTargetSequences);
		for (Exclusion reason : Exclusion.values()) {
			diagnostics.put("targetExcluded." + reason, targetExclusions.getOrDefault(reason, 0));
			diagnostics.put("entrapmentExcluded." + reason, entrapmentExclusions.getOrDefault(reason, 0));
		}
		diagnostics.put("targetDraws", draws);
		diagnostics.put("assignmentAttempts", attempts);
		diagnostics.put("concurrencyRejections", concurrencyRejections);
		diagnostics.put("matchingWork", matchingWork);
		diagnostics.put("peakConcurrentPeptides", schedule.peak());
		diagnostics.put("provenInsufficientDistinctTargetSequences", eligibleTargetSequences < options.peptides());
		if (matching != null) {
			diagnostics.put("lastAssignmentStatus", matching.status());
			diagnostics.put("lastAssignmentFixedIntervalOverlapRows", matching.fixedOverlap());
			diagnostics.put("lastAssignmentMeasuredPeakOverlapRows", matching.measuredOverlap());
			diagnostics.put("lastAssignmentBothOverlapsRows", matching.bothOverlaps());
			diagnostics.put("lastAssignmentAnyOverlapRows", matching.fixedOverlap() + matching.measuredOverlap()
					- matching.bothOverlaps());
			diagnostics.put("lastAssignmentGuardCountsComplete", matching.status() != Status.SEARCH_LIMIT_REACHED);
		}
		return new Outcome(status, targets, assignments, diagnostics);
	}

	static final class Schedule {
		private final TreeMap<Double, int[]> events = new TreeMap<>();

		void change(Row row, int delta) {
			change(row.start(), 0, delta);
			change(row.stop(), 1, delta);
		}

		private void change(double time, int kind, int delta) {
			int[] counts = events.computeIfAbsent(time, key -> new int[2]);
			counts[kind] += delta;
			if (counts[0] == 0 && counts[1] == 0) {
				events.remove(time);
			}
		}

		int peak() {
			int peak = 0;
			int active = 0;
			for (int[] counts : events.values()) {
				active += counts[0];
				peak = Math.max(peak, active);
				active -= counts[1];
			}
			return peak;
		}
	}
}
