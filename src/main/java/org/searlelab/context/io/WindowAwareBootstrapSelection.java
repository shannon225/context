package org.searlelab.context.io;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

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
	private final double bufferSeconds;
	private final int entrapmentPeakBoundsMissing;
	private final int eligibleTargets;
	private final int eligibleTargetSequences;

	WindowAwareBootstrapSelection(BootstrapOptions options, List<Row> rows, FixedWindowGrid grid, double bufferSeconds) {
		this.options = options;
		this.rows = rows;
		this.bufferSeconds = bufferSeconds;
		placements = new ArrayList<>(rows.size());
		int eligible = 0;
		Set<String> sequences = new HashSet<>();
		int missingBounds = 0;
		for (Row row : rows) {
			if (row.validTarget() && !row.hasMeasuredPeak()) {
				missingBounds++;
			}
			MassWindow window = grid.place(row);
			if (window == null) {
				placements.add(null);
			} else {
				placements.add(new Target(row, window));
				eligible++;
				sequences.add(row.sequence());
			}
		}
		entrapmentPeakBoundsMissing = missingBounds;
		eligibleTargets = eligible;
		eligibleTargetSequences = sequences.size();
		rowsByMz = rows.stream().filter(row -> row.validTarget() && row.hasMeasuredPeak())
				.sorted(Comparator.comparingDouble(Row::mz)).toList();
	}

	Outcome select(int seed) {
		List<Target> targets = new ArrayList<>();
		Set<String> selected = new HashSet<>();
		Map<Set<Target>, Set<Target>> failedCompletions = new HashMap<>();
		Schedule schedule = new Schedule();
		int randomState = 1 + seed;
		int draws = 0;
		int attempts = 0;
		int concurrencyRejections = 0;
		long matchingWork = 0;
		Status status = Status.TARGET_SEARCH_LIMIT_REACHED;
		WindowAwareEntrapmentMatcher.Result matching = null;
		List<List<Row>> assignments = List.of();
		while (attempts < BootstrapOptions.MAX_ASSIGNMENT_ATTEMPTS && eligibleTargetSequences >= options.peptides()) {
			// Draw original library indices and keep advancing the same seed stream during replacement rounds.
			while (targets.size() < options.peptides() && draws < BootstrapOptions.MAX_TARGET_DRAWS) {
				randomState = RandomGenerator.randomInt(randomState);
				draws++;
				Target candidate = placements.get((int) (Math.abs((long) randomState) % rows.size()));
				if (candidate == null || selected.contains(candidate.row.sequence())) {
					continue;
				}
				// Only a complete, previously failed combination rules out this placement.
				if (!failedCompletions.isEmpty() && targets.size() + 1 == options.peptides()
						&& failedCompletions.getOrDefault(Set.copyOf(targets), Set.of()).contains(candidate)) {
					continue;
				}
				schedule.change(candidate.row, 1);
				if (options.maxConcurrentPeptides() != null && schedule.peak() > options.maxConcurrentPeptides()) {
					concurrencyRejections++;
					schedule.change(candidate.row, -1);
					// A later target replacement can make this schedule fit.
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
					options.entrapmentsPerTarget(), bufferSeconds, BootstrapOptions.MAX_MATCHING_WORK);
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
			if (attempts == BootstrapOptions.MAX_ASSIGNMENT_ATTEMPTS || draws == BootstrapOptions.MAX_TARGET_DRAWS) {
				status = Status.NO_COMPLETE_MATCHING_FOR_TARGET_SET;
				break;
			}
			for (int idx = matching.unfilled().size() - 1; idx >= 0; idx--) {
				Target removed = targets.remove((int) matching.unfilled().get(idx));
				schedule.change(removed.row, -1);
				selected.remove(removed.row.sequence());
				if (matching.unfilled().size() == 1) {
					failedCompletions.computeIfAbsent(Set.copyOf(targets), key -> new HashSet<>()).add(removed);
				}
			}
		}

		Map<String, Object> diagnostics = new TreeMap<>();
		diagnostics.put("libraryRows", rows.size());
		diagnostics.put("eligibleTargetRows", eligibleTargets);
		diagnostics.put("eligibleTargetSequences", eligibleTargetSequences);
		diagnostics.put("excludedTargetRows", rows.size() - eligibleTargets);
		diagnostics.put("excludedEntrapmentRowsWithoutValidPeakBounds", entrapmentPeakBoundsMissing);
		diagnostics.put("targetDraws", draws);
		diagnostics.put("assignmentAttempts", attempts);
		diagnostics.put("concurrencyRejections", concurrencyRejections);
		diagnostics.put("matchingWork", matchingWork);
		diagnostics.put("peakConcurrentPeptides", schedule.peak());
		diagnostics.put("maxConcurrentTargetWindows", maxConcurrentTargetWindows(targets));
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

	private record WindowEvent(List<MassWindow> starts, List<MassWindow> ends) {
		WindowEvent() {
			this(new ArrayList<>(), new ArrayList<>());
		}
	}

	static int maxConcurrentTargetWindows(List<Target> targets) {
		Map<Double, WindowEvent> events = new TreeMap<>();
		for (Target target : targets) {
			events.computeIfAbsent(target.row().start(), ignored -> new WindowEvent()).starts().add(target.window());
			events.computeIfAbsent(target.row().stop(), ignored -> new WindowEvent()).ends().add(target.window());
		}
		Map<MassWindow, Integer> active = new HashMap<>();
		int peak = 0;
		for (WindowEvent event : events.values()) {
			// Closed schedules count both targets at a shared start/end time.
			for (MassWindow window : event.starts()) {
				active.merge(window, 1, Integer::sum);
			}
			peak = Math.max(peak, active.size());
			for (MassWindow window : event.ends()) {
				active.compute(window, (key, count) -> count == 1 ? null : count - 1);
			}
		}
		return peak;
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
