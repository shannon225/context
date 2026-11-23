package org.searlelab.context.io;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.searlelab.context.io.BootstrapLibraryMetadata.Row;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Status;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Target;

final class WindowAwareEntrapmentMatcher {
	record Result(Status status, List<List<Row>> assignments, List<Integer> unfilled, int work,
			int fixedOverlap, int measuredOverlap, int bothOverlaps) {
	}

	private record GuardOverlap(boolean fixed, boolean measured) {
	}

	private record Step(int from, Row row) {
	}

	static Result assign(List<Target> targets, Set<String> selectedSequences, List<Row> rowsByMz,
			int quota, int maxWork) {
		if (quota == 0) {
			return new Result(Status.COMPLETE, targets.stream().map(target -> List.<Row>of()).toList(),
					List.of(), 0, 0, 0, 0);
		}
		Map<Row, GuardOverlap> guardResults = new IdentityHashMap<>();
		Work work = new Work(maxWork);
		List<List<Row>> candidates = new ArrayList<>(targets.size());
		Status status;
		List<Integer> unfilled = new ArrayList<>();
		List<List<Row>> assignments = List.of();
		try {
			for (Target target : targets) {
				double mz = target.row().mz();
				double tolerance = mz * TargetedBootstrapper.MAX_ENTRAPMENT_PPM / 1_000_000;
				double upperMz = mz + tolerance;
				int first = TargetedBootstrapper.firstAtOrAbove(rowsByMz, Row::mz, mz - tolerance);
				List<Row> eligible = new ArrayList<>();
				for (int i = first; i < rowsByMz.size() && rowsByMz.get(i).mz() <= upperMz; i++) {
					work.examine();
					Row row = rowsByMz.get(i);
					if (row.charge() != target.row().charge() || selectedSequences.contains(row.sequence())) {
						continue;
					}
					GuardOverlap overlap = guardResults.computeIfAbsent(row, candidate -> overlap(candidate, targets));
					if (!overlap.fixed && !overlap.measured) {
						eligible.add(row);
					}
				}
				eligible.sort(Comparator.comparingDouble(row -> Math.abs(row.mz() - mz)));
				// For this target, only the closest eligible row for a given sequence can improve the match.
				Map<String, Row> bySequence = new LinkedHashMap<>();
				eligible.forEach(row -> bySequence.putIfAbsent(row.sequence(), row));
				candidates.add(new ArrayList<>(bySequence.values()));
			}
			List<Map<String, Row>> owned = new ArrayList<>(targets.size());
			targets.forEach(target -> owned.add(new LinkedHashMap<>()));
			Map<String, Integer> owners = new HashMap<>();
			for (int target = 0; target < targets.size(); target++) {
				while (owned.get(target).size() < quota) {
					if (!augment(target, candidates, owned, owners, work)) {
						unfilled.add(target);
						break;
					}
				}
			}
			status = unfilled.isEmpty() ? Status.COMPLETE : Status.NO_COMPLETE_MATCHING_FOR_TARGET_SET;
			assignments = owned.stream().map(rows -> List.copyOf(rows.values())).toList();
		} catch (WorkLimitReached e) {
			status = Status.SEARCH_LIMIT_REACHED;
		}

		int fixed = 0;
		int measured = 0;
		int both = 0;
		for (GuardOverlap overlap : guardResults.values()) {
			fixed += overlap.fixed ? 1 : 0;
			measured += overlap.measured ? 1 : 0;
			both += overlap.fixed && overlap.measured ? 1 : 0;
		}
		return new Result(status, assignments, unfilled, work.used, fixed, measured, both);
	}

	private static GuardOverlap overlap(Row candidate, List<Target> targets) {
		boolean fixed = false;
		boolean measured = false;
		for (Target target : targets) {
			if (candidate.mz() < target.window().lower() - BootstrapOptions.MASS_GUARD_MZ
					|| candidate.mz() > target.window().upper() + BootstrapOptions.MASS_GUARD_MZ) {
				continue;
			}
			double start = target.row().start() - BootstrapOptions.TIME_GUARD_SECONDS;
			double stop = target.row().stop() + BootstrapOptions.TIME_GUARD_SECONDS;
			fixed |= candidate.start() <= stop && candidate.stop() >= start;
			measured |= candidate.peakStart() <= stop && candidate.peakStop() >= start;
			if (fixed && measured) {
				break;
			}
		}
		return new GuardOverlap(fixed, measured);
	}

	private static boolean augment(int root, List<List<Row>> candidates, List<Map<String, Row>> owned,
			Map<String, Integer> owners, Work work) {
		ArrayDeque<Integer> queue = new ArrayDeque<>();
		Map<Integer, Step> previous = new HashMap<>();
		queue.add(root);
		previous.put(root, null);
		while (!queue.isEmpty()) {
			int target = queue.removeFirst();
			for (Row candidate : candidates.get(target)) {
				work.examine();
				Integer owner = owners.get(candidate.sequence());
				if (owner == null) {
					Row replacement = candidate;
					for (int recipient = target; ; ) {
						owners.put(replacement.sequence(), recipient);
						owned.get(recipient).put(replacement.sequence(), replacement);
						Step step = previous.get(recipient);
						if (step == null) {
							return true;
						}
						owned.get(recipient).remove(step.row.sequence());
						replacement = step.row;
						recipient = step.from;
					}
				}
				if (!previous.containsKey(owner)) {
					previous.put(owner, new Step(target, candidate));
					queue.addLast(owner);
				}
			}
		}
		return false;
	}

	private static final class Work {
		private final int max;
		private int used;

		Work(int max) {
			this.max = max;
		}

		void examine() {
			if (used == max) {
				throw new WorkLimitReached();
			}
			used++;
		}
	}

	private static final class WorkLimitReached extends RuntimeException {
		private static final long serialVersionUID = 1L;
	}
}
