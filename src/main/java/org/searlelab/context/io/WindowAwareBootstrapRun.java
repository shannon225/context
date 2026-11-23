package org.searlelab.context.io;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.DataFormatException;

import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.context.io.BootstrapLibraryMetadata.Row;
import org.searlelab.context.io.FixedWindowGrid.MassWindow;
import org.searlelab.context.io.FixedWindowGrid.Scan;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Outcome;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Status;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Target;
import org.searlelab.msrawjava.io.encyclopedia.EncyclopeDIAFile;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.PrecursorScan;
import org.searlelab.msrawjava.model.Range;
import org.searlelab.msrawjava.model.WindowData;

final class WindowAwareBootstrapRun {
	static void execute(TargetedBootstrapper bootstrapper, Path libraryPath, Path source, BootstrapOptions options)
			throws Exception {
		if (!Files.isRegularFile(libraryPath) || !Files.isReadable(libraryPath)) {
			throw new IOException("Unreadable library: " + libraryPath);
		}
		if (!Files.isRegularFile(source) || !Files.isReadable(source)) {
			throw new IOException("Unreadable DIA file: " + source);
		}
		Path output = options.outputDirectory().toAbsolutePath().normalize();
		if (Files.exists(output)) {
			throw new IOException("The window-aware output directory must be fresh: " + output);
		}

		String sourceName = source.getFileName().toString();
		String base = sourceName.replaceFirst("\\.dia$", "");
		EncyclopeDIAFile dia = new EncyclopeDIAFile();
		try {
			dia.openFile(source.toFile());
			FixedWindowGrid grid = FixedWindowGrid.read(dia);
			List<Row> rows = BootstrapLibraryMetadata.load(libraryPath.toFile(), 60 * options.rtHalfWindowMin());
			WindowAwareBootstrapSelection selection = new WindowAwareBootstrapSelection(options, rows, grid);
			Files.createDirectories(output.getParent());
			Files.createDirectory(output);
			IOException failures = new IOException("One or more seeds failed. See summaries in " + output);
			for (int seed = 1; ; seed++) {
				String prefix = base + "_masked" + seed;
				try {
					runSeed(bootstrapper, dia, grid, selection, options, output, sourceName, prefix, seed);
				} catch (Exception e) {
					failures.addSuppressed(e);
				}
				if (seed == options.seeds()) {
					break;
				}
			}
			if (failures.getSuppressed().length != 0) {
				throw failures;
			}
		} finally {
			dia.close();
		}
	}

	private static void runSeed(TargetedBootstrapper bootstrapper, EncyclopeDIAFile dia, FixedWindowGrid grid,
			WindowAwareBootstrapSelection selection, BootstrapOptions options, Path output, String sourceName,
			String prefix, int seed) throws Exception {
		long started = System.nanoTime();
		Map<String, Object> summary = new TreeMap<>();
		Outcome outcome = selection.select(seed);
		summary.putAll(outcome.diagnostics());
		summary.put("status", outcome.status());
		summary.put("seed", seed);
		summary.put("mode", options.mode().cliName);
		summary.put("maxConcurrentPeptides", options.maxConcurrentPeptides());
		summary.put("rtHalfWindowMin", options.rtHalfWindowMin());
		summary.put("targetMassGuardMz", BootstrapOptions.MASS_GUARD_MZ);
		summary.put("targetTimeGuardSeconds", BootstrapOptions.TIME_GUARD_SECONDS);
		summary.put("precursorEdgeMinimumMz", options.mode().minEdgeMz);
		summary.put("entrapmentsPerTarget", options.entrapmentsPerTarget());
		summary.put("maxTargetDraws", options.maxTargetDraws());
		summary.put("maxAssignmentAttempts", options.maxAssignmentAttempts());
		summary.put("maxMatchingWorkPerAttempt", options.maxMatchingWork());
		summary.put("requestedTargets", options.peptides());
		summary.put("requestedEntrapments", options.peptides() * options.entrapmentsPerTarget());
		summary.put("selectedTargets", outcome.targets().size());
		summary.put("assignedEntrapments", outcome.assignments().stream().mapToInt(List::size).sum());
		summary.put("sourceStoredWindows", grid.windowCount());

		String summaryName = prefix + "_run_summary.tsv";
		Path staging = Files.createTempDirectory(output, ".seed-" + seed + "-");
		List<String> files = List.of(prefix + "_assay.dia", prefix + "_assay.txt",
				prefix + "_entrapment_assignments.tsv", summaryName);
		List<Path> published = new ArrayList<>();
		try {
			if (outcome.status() != Status.COMPLETE) {
				writeSummary(staging.resolve(summaryName), summary, started);
				Files.move(staging.resolve(summaryName), output.resolve(summaryName));
				throw new IOException("Seed " + seed + ": " + outcome.status());
			}

			ArrayList<IsolationWindow> assay = new ArrayList<>();
			for (int i = 0; i < outcome.targets().size(); i++) {
				assay.add(outcome.targets().get(i).row().assayRow(false));
				outcome.assignments().get(i).forEach(row -> assay.add(row.assayRow(true)));
			}
			MaskStats mask = writeMask(dia, grid, outcome.targets(), sourceName, staging.resolve(files.get(0)));
			summary.put("retainedMS1", mask.precursorCount);
			summary.put("retainedMS2", mask.fragmentCount);
			summary.put("retainedMS2Fractions", mask.fractionCount);
			summary.put("selectedStoredWindows", mask.scans.size());
			summary.put("targetMS2WithinObservedPeaks", mask.scansInsidePeaks);
			int entrapmentsWithOverlap = 0;
			for (List<Row> assignments : outcome.assignments()) {
				for (Row row : assignments) {
					if (mask.scans.entrySet().stream().anyMatch(entry -> entry.getKey().edgeDistance(row.mz()) >= 0
							&& entry.getValue().stream().anyMatch(scan -> row.peakStart() <= scan.time()
									&& scan.time() <= row.peakStop()))) {
						entrapmentsWithOverlap++;
					}
				}
			}
			summary.put("assignedEntrapmentsWithRetainedMS2WithinObservedPeak", entrapmentsWithOverlap);
			bootstrapper.writeAssayList(assay, staging.resolve(files.get(1)));
			bootstrapper.writeEntrapmentAssignments(assay, options.entrapmentsPerTarget(), staging.resolve(files.get(2)));
			writeSummary(staging.resolve(summaryName), summary, started);
			for (String file : files) {
				Path destination = output.resolve(file);
				Files.move(staging.resolve(file), destination);
				published.add(destination);
			}
		} catch (Exception e) {
			if (outcome.status() == Status.COMPLETE) {
				for (Path file : published) {
					try {
						Files.deleteIfExists(file);
					} catch (IOException cleanupError) {
						e.addSuppressed(cleanupError);
					}
				}
				summary.put("status", "ERROR");
				summary.put("error", e.toString());
				try {
					writeSummary(staging.resolve(summaryName), summary, started);
					Files.move(staging.resolve(summaryName), output.resolve(summaryName));
				} catch (IOException reportError) {
					e.addSuppressed(reportError);
				}
			}
			throw e;
		} finally {
			for (String file : files) {
				Files.deleteIfExists(staging.resolve(file));
			}
			Files.delete(staging);
		}
	}

	private record MaskStats(int precursorCount, int fragmentCount, int fractionCount, long scansInsidePeaks,
			Map<MassWindow, List<Scan>> scans) {
	}

	private static MaskStats writeMask(EncyclopeDIAFile source, FixedWindowGrid grid, List<Target> targets,
			String sourceName, Path output) throws IOException, SQLException, DataFormatException {
		EncyclopeDIAFile masked = new EncyclopeDIAFile();
		Set<Integer> precursorIds = new HashSet<>();
		Set<Integer> fragmentIds = new HashSet<>();
		Set<Integer> fractions = new HashSet<>();
		Map<MassWindow, List<Scan>> retained = new HashMap<>();
		HashMap<Range, WindowData> ranges = new HashMap<>();
		long scansInsidePeaks = 0;
		try {
			masked.openFile();
			masked.setFileName(sourceName, null, sourceName);
			masked.addMetadata(source.getMetadata());
			masked.setFractionNames(source.getFractionNames());
			for (Target target : targets) {
				Row row = target.row();
				MassWindow window = target.window();
				Map<Integer, Scan> expected = new HashMap<>();
				for (Scan scan : grid.scans(window, row.start(), row.stop())) {
					if (scan.time() >= row.peakStart() && scan.time() <= row.peakStop()) {
						scansInsidePeaks++;
					}
					if (fragmentIds.add(scan.index())) {
						expected.put(scan.index(), scan);
						fractions.add(scan.fraction());
						retained.computeIfAbsent(window, key -> new ArrayList<>()).add(scan);
					}
				}

				float start = Math.nextDown((float) row.start());
				float stop = Math.nextUp((float) row.stop());
				if (!expected.isEmpty()) {
					ArrayList<FragmentScan> fragments = new ArrayList<>();
					double midpoint = window.lower() + (window.upper() - window.lower()) / 2;
					for (FragmentScan scan : source.getStripes(midpoint, start, stop, false)) {
						Scan exact = expected.remove(scan.getSpectrumIndex());
						if (exact != null) {
							if (scan.getFraction() != exact.fraction() || scan.getScanStartTime() != (float) exact.time()) {
								throw new IOException("Spectrum metadata does not match the source index: " + exact.index());
							}
							fragments.add(scan.withIsolationWindow(window.lower(), window.upper()));
						}
					}
					if (!expected.isEmpty()) {
						throw new IOException("Could not read " + expected.size() + " selected MS2 scans for " + row.sequence());
					}
					masked.addStripe(fragments);
				}

				Range range = new Range(window.lower(), window.upper());
				WindowData data = source.getRanges().get(range);
				ranges.putIfAbsent(range, data == null ? new WindowData(0, 0) : data);
				ArrayList<PrecursorScan> precursors = source.getPrecursors(start, stop);
				precursors.removeIf(scan -> scan.getScanStartTime() < row.start() || scan.getScanStartTime() > row.stop()
						|| scan.getIsolationWindowLower() > window.lower() || scan.getIsolationWindowUpper() < window.upper()
						|| !precursorIds.add(scan.getSpectrumIndex()));
				masked.addPrecursor(precursors);
			}
			masked.setRanges(ranges);
			masked.saveAsFile(output.toFile());
			return new MaskStats(precursorIds.size(), fragmentIds.size(), fractions.size(), scansInsidePeaks, retained);
		} finally {
			masked.close();
		}
	}

	private static void writeSummary(Path output, Map<String, Object> summary, long started) throws IOException {
		summary.put("seedElapsedMillis", (System.nanoTime() - started) / 1_000_000);
		try (BufferedWriter writer = Files.newBufferedWriter(output)) {
			writer.write("metric\tvalue");
			writer.newLine();
			for (Map.Entry<String, Object> entry : summary.entrySet()) {
				writer.write(entry.getKey() + "\t" + entry.getValue().toString().replaceAll("[\\t\\r\\n]", " "));
				writer.newLine();
			}
		}
	}
}
