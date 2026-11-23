package org.searlelab.context.io;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.searlelab.context.io.BootstrapLibraryMetadata.Row;
import org.searlelab.context.io.BootstrapOptions.WindowMode;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Schedule;
import org.searlelab.msrawjava.io.encyclopedia.EncyclopeDIAFile;

import edu.washington.gs.maccoss.encyclopedia.utils.math.RandomGenerator;

/** Traces target admission and library coverage without writing assays or assigning entrapments. */
public final class BootstrapCapacityProbe {
	private static final String DEFAULT_CHECKPOINTS = "1000,5000,25000,100000,250000,1000000";
	private static final String USAGE = """
			Usage: bootstrap-capacity <library.elib> <acquisition.dia> <m1|m1-edge03>
			  <max-concurrent-peptides> <new-output.tsv> [targets=500]
			  [rt-half-window-min=2] [seeds=3] [draw-checkpoints=1000,5000,25000,100000,250000,1000000]
			Checkpoints must be positive and strictly increasing. Output contains one row per seed and checkpoint.
			This probe traces target selection and library coverage. It writes no assays and assigns no entrapments.
			""";

	private BootstrapCapacityProbe() {
	}

	public static void main(String[] args) throws Exception {
		if (args.length == 1 && ("--help".equals(args[0]) || "-h".equals(args[0]))) {
			System.out.print(USAGE);
			return;
		}
		if (args.length < 5 || args.length > 9) {
			throw new IllegalArgumentException(USAGE);
		}
		WindowMode mode = WindowMode.parse(args[2]);
		int cap = positiveInteger(args[3], "max-concurrent-peptides");
		Path output = Path.of(args[4]);
		int requested = args.length > 5 ? positiveInteger(args[5], "targets") : 500;
		double halfMinutes = args.length > 6 ? Double.parseDouble(args[6]) : 2;
		if (!(halfMinutes > 0 && halfMinutes * 60 < Float.MAX_VALUE)) {
			throw new IllegalArgumentException("rt-half-window-min must be positive and finite");
		}
		int seeds = args.length > 7 ? positiveInteger(args[7], "seeds") : 3;
		int[] checkpoints = parseCheckpoints(args.length > 8 ? args[8] : DEFAULT_CHECKPOINTS);
		if (Files.exists(output)) {
			throw new IOException("Choose a new output TSV: " + output);
		}
		Path library = Path.of(args[0]);
		Path acquisition = Path.of(args[1]);
		if (!Files.isRegularFile(library) || !Files.isReadable(library)) {
			throw new IOException("Unreadable library: " + library);
		}
		if (!Files.isRegularFile(acquisition) || !Files.isReadable(acquisition)) {
			throw new IOException("Unreadable acquisition: " + acquisition);
		}

		List<Row> rows = BootstrapLibraryMetadata.load(library.toFile(), 60 * halfMinutes);
		EncyclopeDIAFile dia = new EncyclopeDIAFile();
		try {
			dia.openFile(acquisition.toFile());
			FixedWindowGrid grid = FixedWindowGrid.read(dia);
			Probe probe = new Probe(rows, grid, mode);
			try (BufferedWriter writer = Files.newBufferedWriter(output, StandardOpenOption.CREATE_NEW,
					StandardOpenOption.WRITE)) {
				writer.write("mode\tseed\tmaxConcurrentPeptides\trequestedTargets\trtHalfWindowMin\tdraws"
						+ "\tlibraryRows\tuniqueRowsVisited\teligibleRows\teligibleRowsVisited"
						+ "\teligibleSequences\teligibleSequencesVisited\tacceptedTargets\tpeakConcurrent"
						+ "\tcapacityRejectedDraws\tlastAcceptanceDraw\tfirstDrawAtCapacity\tfirstDrawRequestedTargets"
						+ "\tfirstDrawAllEligibleSequences\tfirstDrawAllEligibleRows");
				writer.newLine();
				for (int seed = 1; ; seed++) {
					for (Checkpoint point : probe.trace(seed, requested, cap, checkpoints)) {
						writer.write(String.join("\t", mode.cliName, Integer.toString(seed), Integer.toString(cap),
								Integer.toString(requested), Double.toString(halfMinutes), Long.toString(point.draws),
								Integer.toString(rows.size()), Integer.toString(point.uniqueRowsVisited),
								Integer.toString(probe.eligibleRows), Integer.toString(point.eligibleRowsVisited),
								Integer.toString(probe.eligibleSequences), Integer.toString(point.eligibleSequencesVisited),
								Integer.toString(point.acceptedTargets), Integer.toString(point.peakConcurrent),
								Long.toString(point.capacityRejectedDraws), reached(point.lastAcceptanceDraw),
								reached(point.firstDrawAtCapacity), reached(point.firstDrawRequestedTargets),
								reached(point.firstDrawAllEligibleSequences),
								reached(point.firstDrawAllEligibleRows)));
						writer.newLine();
					}
					if (seed == seeds) {
						break;
					}
				}
			}
		} finally {
			dia.close();
		}
	}

	private static String reached(long draw) {
		return draw == 0 ? "" : Long.toString(draw);
	}

	private static int positiveInteger(String value, String label) {
		try {
			int number = Integer.parseInt(value);
			if (number > 0) {
				return number;
			}
		} catch (NumberFormatException ignored) {
			// Report a consistent error for both syntax and range.
		}
		throw new IllegalArgumentException(label + " must be a positive integer: " + value);
	}

	static int[] parseCheckpoints(String value) {
		int[] points = Arrays.stream(value.split(",", -1))
				.mapToInt(point -> positiveInteger(point.trim(), "draw checkpoint")).toArray();
		for (int i = 1; i < points.length; i++) {
			if (points[i] <= points[i - 1]) {
				throw new IllegalArgumentException("Draw checkpoints must be strictly increasing");
			}
		}
		return points;
	}

	record Checkpoint(long draws, int uniqueRowsVisited, int eligibleRowsVisited, int eligibleSequencesVisited,
			int acceptedTargets, int peakConcurrent, long capacityRejectedDraws, long lastAcceptanceDraw,
			long firstDrawAtCapacity, long firstDrawRequestedTargets, long firstDrawAllEligibleSequences,
			long firstDrawAllEligibleRows) {
	}

	static final class Probe {
		private final List<Row> rows;
		private final BitSet eligible;
		private final int eligibleRows;
		private final int eligibleSequences;

		Probe(List<Row> rows, FixedWindowGrid grid, WindowMode mode) {
			if (rows.isEmpty()) {
				throw new IllegalArgumentException("The library contains no precursor rows");
			}
			this.rows = rows;
			eligible = new BitSet(rows.size());
			Set<String> sequences = new HashSet<>();
			for (int i = 0; i < rows.size(); i++) {
				Row row = rows.get(i);
				if (grid.place(row, mode).exclusion() == null) {
					eligible.set(i);
					sequences.add(row.sequence());
				}
			}
			eligibleRows = eligible.cardinality();
			eligibleSequences = sequences.size();
		}

		List<Checkpoint> trace(int seed, int requested, int cap, int[] checkpoints) {
			BitSet visitedRows = new BitSet(rows.size());
			BitSet rejectedByCap = new BitSet(rows.size());
			Set<String> visitedSequences = new HashSet<>();
			Set<String> accepted = new HashSet<>();
			Schedule schedule = new Schedule();
			List<Checkpoint> result = new ArrayList<>(checkpoints.length);
			int state = 1 + seed;
			int eligibleRowsVisited = 0;
			long rejectedDraws = 0;
			long lastAccepted = 0;
			long capDraw = 0;
			long goalDraw = 0;
			long allSequencesDraw = 0;
			long allRowsDraw = 0;
			int nextCheckpoint = 0;
			for (long draw = 1; draw <= checkpoints[checkpoints.length - 1]; draw++) {
				state = RandomGenerator.randomInt(state);
				int index = (int) (Math.abs((long) state) % rows.size());
				boolean firstVisit = !visitedRows.get(index);
				visitedRows.set(index);
				if (eligible.get(index)) {
					Row row = rows.get(index);
					if (firstVisit) {
						eligibleRowsVisited++;
						if (eligibleRowsVisited == eligibleRows) {
							allRowsDraw = draw;
						}
						if (visitedSequences.add(row.sequence()) && visitedSequences.size() == eligibleSequences) {
							allSequencesDraw = draw;
						}
					}
					if (accepted.size() < requested && !accepted.contains(row.sequence())) {
						// Admission only adds intervals. A rejected row cannot become feasible later in this trace.
						if (!rejectedByCap.get(index)) {
							schedule.change(row, 1);
							int candidatePeak = schedule.peak();
							if (candidatePeak > cap) {
								schedule.change(row, -1);
								rejectedByCap.set(index);
							} else {
								accepted.add(row.sequence());
								lastAccepted = draw;
								if (candidatePeak == cap && capDraw == 0) {
									capDraw = draw;
								}
								if (accepted.size() == requested) {
									goalDraw = draw;
								}
							}
						}
						if (rejectedByCap.get(index)) {
							rejectedDraws++;
						}
					}
				}
				if (draw == checkpoints[nextCheckpoint]) {
					result.add(new Checkpoint(draw, visitedRows.cardinality(), eligibleRowsVisited,
							visitedSequences.size(), accepted.size(), schedule.peak(), rejectedDraws, lastAccepted,
							capDraw, goalDraw, allSequencesDraw, allRowsDraw));
					nextCheckpoint++;
				}
			}
			return result;
		}
	}
}
