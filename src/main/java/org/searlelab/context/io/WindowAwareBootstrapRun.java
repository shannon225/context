package org.searlelab.context.io;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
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
import org.searlelab.context.encyclopedia.EncyclopediaTwo;
import org.searlelab.context.io.BootstrapLibraryMetadata.LibraryRows;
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
			// Selection and masking share one exact scan index for all seeds.
			FixedWindowGrid grid = FixedWindowGrid.read(dia);
			LibraryRows library = BootstrapLibraryMetadata.load(libraryPath.toFile(), 60 * options.rtHalfWindowMin());
			RtBuffer buffer = resolveBuffer(options.rtBufferSeconds(), library.expectedPeakWidth(),
					BootstrapLibraryMetadata.positiveMetadataNumber(dia.getMetadata().get("gradientDurationSeconds")),
					grid.recordedMs2Span());
			WindowAwareBootstrapSelection selection =
					new WindowAwareBootstrapSelection(options, library.rows(), grid, buffer.seconds());
			Files.createDirectories(output.getParent());
			Files.createDirectory(output);
			IOException failures = new IOException("One or more seeds failed. See summaries in " + output);
			for (int seed = 1; ; seed++) {
				String prefix = base + "_masked" + seed;
				try {
					runSeed(bootstrapper, dia, grid, selection, options, buffer, output, sourceName, prefix, seed);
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
			WindowAwareBootstrapSelection selection, BootstrapOptions options, RtBuffer buffer, Path output, String sourceName,
			String prefix, int seed) throws Exception {
		long started = System.nanoTime();
		Map<String, Object> summary = new TreeMap<>();
		Outcome outcome = selection.select(seed);
		summary.putAll(outcome.diagnostics());
		summary.put("status", outcome.status());
		summary.put("seed", seed);
		summary.put("mode", "fixed");
		summary.put("maxConcurrentPeptides", options.maxConcurrentPeptides() == null ? "uncapped" : options.maxConcurrentPeptides());
		summary.put("rtHalfWindowMin", options.rtHalfWindowMin());
		summary.put("rtBufferSecondsPerSide", buffer.seconds());
		summary.put("rtBufferSource", buffer.source());
		summary.put("entrapmentsPerTarget", options.entrapmentsPerTarget());
		summary.put("maxTargetDraws", BootstrapOptions.MAX_TARGET_DRAWS);
		summary.put("maxAssignmentAttempts", BootstrapOptions.MAX_ASSIGNMENT_ATTEMPTS);
		summary.put("maxMatchingWorkPerAttempt", BootstrapOptions.MAX_MATCHING_WORK);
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
			summary.put("retainedMS2Fractions", mask.fractionCount());
			summary.put("selectedStoredWindows", mask.scans().size());
			verifyMask(staging.resolve(files.get(0)), mask, grid, outcome.targets(), summary);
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

	record RtBuffer(double seconds, String source) {
	}

	static RtBuffer resolveBuffer(Double override, Double libraryWidth, Double gradientSeconds, double ms2Span)
			throws IOException {
		if (override != null) {
			return new RtBuffer(override, "command_line");
		}
		if (libraryWidth != null) {
			return new RtBuffer(libraryWidth, "library_expected_peak_width");
		}
		if (gradientSeconds != null) {
			return new RtBuffer(0.025 * gradientSeconds, "acquisition_gradient_duration");
		}
		if (Double.isFinite(ms2Span) && ms2Span > 0) {
			return new RtBuffer(0.025 * ms2Span, "recorded_ms2_rt_span");
		}
		throw new IOException("Cannot resolve an RT buffer from the input metadata; supply --rt-buffer in seconds per side");
	}

	record MaskStats(int precursorCount, int fragmentCount, int fractionCount,
			Map<MassWindow, ArrayList<Scan>> scans, Map<Range, WindowData> ranges, Map<Range, List<MassWindow>> members) {
	}

	static MaskStats writeMask(EncyclopeDIAFile source, FixedWindowGrid grid, List<Target> targets,
			String sourceName, Path output) throws IOException, SQLException, DataFormatException {
		EncyclopeDIAFile masked = new EncyclopeDIAFile();
		Set<Integer> precursorIds = new HashSet<>();
		Set<Integer> fragmentIds = new HashSet<>();
		Set<Integer> fractions = new HashSet<>();
		Map<MassWindow, ArrayList<Scan>> retained = new HashMap<>();
		HashMap<Range, WindowData> ranges = new HashMap<>();
		try {
			masked.openFile();
			masked.setFileName(sourceName, null, sourceName);
			masked.addMetadata(source.getMetadata());
			masked.setFractionNames(source.getFractionNames());
			// Only selected targets enter this loop. Overlapping schedules contribute each source scan once.
			for (Target target : targets) {
				Row row = target.row();
				MassWindow window = target.window();
				Map<Integer, Scan> expected = new HashMap<>();
				for (Scan scan : grid.scans(window, row.start(), row.stop())) {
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
					// A midpoint query can also return overlapping windows. Exact source IDs select the intended scans.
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

				ArrayList<PrecursorScan> precursors = source.getPrecursors(start, stop);
				precursors.removeIf(scan -> scan.getScanStartTime() < row.start() || scan.getScanStartTime() > row.stop()
						|| scan.getIsolationWindowLower() > window.lower() || scan.getIsolationWindowUpper() < window.upper()
						|| !precursorIds.add(scan.getSpectrumIndex()));
				masked.addPrecursor(precursors);
			}
			var sourceRanges = source.getRanges();
			var rangeOrder = java.util.Comparator.comparingDouble(Range::getStart).thenComparingDouble(Range::getStop);
			var orderedSourceRanges = sourceRanges.keySet().stream().sorted(rangeOrder).toList();
			Map<Range, List<MassWindow>> members = new HashMap<>();
			for (MassWindow window : retained.keySet().stream().sorted(FixedWindowGrid.WINDOW_ORDER).toList()) {
				Range exact = new Range(window.lower(), window.upper());
				Range representative = orderedSourceRanges.stream()
						.filter(range -> range.hashCode() == exact.hashCode() && range.equals(exact))
						.findFirst().orElse(exact);
				members.computeIfAbsent(representative, key -> new ArrayList<>()).add(window);
			}
			for (Range representative : members.keySet()) {
				ranges.put(representative, sourceRanges.getOrDefault(representative, new WindowData(0, 0)));
			}
			masked.setRanges(ranges);
			masked.saveAsFile(output.toFile());
			restoreExactRetentionTimes(output, retained);
			return new MaskStats(precursorIds.size(), fragmentIds.size(), fractions.size(), retained, ranges, members);
		} finally {
			masked.close();
		}
	}

	private static void restoreExactRetentionTimes(Path stagedMask, Map<MassWindow, ArrayList<Scan>> retained)
			throws IOException, SQLException {
		// FragmentScan exposes float RT. Update the staged output only if the stored source had finer precision.
		List<Scan> rounded = retained.values().stream().flatMap(List::stream)
				.filter(scan -> (double) (float) scan.time() != scan.time()).toList();
		if (rounded.isEmpty()) {
			return;
		}
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + stagedMask);
				var update = connection.prepareStatement("UPDATE spectra SET ScanStartTime = ? WHERE SpectrumIndex = ?")) {
			connection.setAutoCommit(false);
			for (Scan scan : rounded) {
				update.setDouble(1, scan.time());
				update.setInt(2, scan.index());
				if (update.executeUpdate() != 1) {
					throw new IOException("Unable to preserve exact RT for MS2 scan " + scan.index());
				}
			}
			connection.commit();
		}
	}

	static void verifyMask(Path path, MaskStats expected, FixedWindowGrid sourceGrid, List<Target> targets,
			Map<String, Object> summary) throws IOException, SQLException {
		EncyclopeDIAFile reopened = new EncyclopeDIAFile();
		try {
			reopened.openFile(path.toFile());
			FixedWindowGrid maskGrid = FixedWindowGrid.read(reopened);
			Map<MassWindow, ArrayList<Scan>> expectedScans = expected.scans();
			if (!maskGrid.scansByWindow().keySet().equals(expectedScans.keySet())) {
				throw new IOException("Reopened DIA has different exact MS2 windows than the selected source scans");
			}
			for (var entry : expectedScans.entrySet()) {
				Set<Scan> distinct = new HashSet<>(entry.getValue());
				List<Scan> actual = maskGrid.scansByWindow().get(entry.getKey());
				if (actual.size() != distinct.size() || !distinct.equals(new HashSet<>(actual))) {
					throw new IOException("Reopened DIA has different scan IDs, fractions, or RTs for " + entry.getKey());
				}
			}
			Map<Range, WindowData> readRanges = reopened.getRanges();
			if (readRanges.size() != expected.ranges().size()) {
				throw new IOException("Reopened DIA has a different number of scorer ranges than the mask");
			}

			int failedStripes = 0;
			// Score eligibility follows the reopened scorer query, while per-target coverage uses exact window identity.
			List<Range> stripes = expected.ranges().keySet().stream().sorted(
					java.util.Comparator.comparingDouble(Range::getStart).thenComparingDouble(Range::getStop)).toList();
			for (int i = 0; i < stripes.size(); i++) {
				Range range = stripes.get(i);
				WindowData stored = readRanges.get(range);
				WindowData expectedData = expected.ranges().get(range);
				if (stored == null || expectedData == null
						|| Float.compare(stored.getAverageDutyCycle(), expectedData.getAverageDutyCycle()) != 0
						|| stored.getNumberOfMSMS() != expectedData.getNumberOfMSMS()
						|| !stored.getIonMobilityRange().equals(expectedData.getIonMobilityRange())
						|| !stored.getRtRange().equals(expectedData.getRtRange())) {
					throw new IOException("Reopened DIA range metadata differs for " + range);
				}
				float duty = stored.getAverageDutyCycle();
				var scoredScans = reopened.getStripes(range.getMiddle(), -Float.MAX_VALUE, Float.MAX_VALUE,
						EncyclopediaTwo.useSqrt);
				List<MassWindow> members = expected.members().get(range);
				Set<Integer> scoredIds = new HashSet<>();
				scoredScans.forEach(scan -> scoredIds.add(scan.getSpectrumIndex()));
				for (MassWindow member : members) {
					if (expectedScans.get(member).stream().anyMatch(scan -> !scoredIds.contains(scan.index()))) {
						throw new IOException("Scorer midpoint for " + range + " misses retained scans from " + member);
					}
				}
				int count = scoredScans.size();
				boolean dutyOk = EncyclopediaTwo.validDutyCycle(duty);
				boolean sufficient = count >= EncyclopediaTwo.MINIMUM_STRIPE_SCANS;
				if (!dutyOk || !sufficient) {
					failedStripes++;
				}
				String key = "stripe." + (i + 1) + ".";
				summary.put(key + "window", range.getStart() + ":" + range.getStop());
				summary.put(key + "exactWindowCount", members.size());
				summary.put(key + "midpointQueryMs2", count);
				summary.put(key + "dutyCycleSeconds", duty);
				summary.put(key + "validDutyCycle", dutyOk);
				summary.put(key + "meetsMinimumMs2", sufficient);
			}
			summary.put("minimumScoringStripeMs2", EncyclopediaTwo.MINIMUM_STRIPE_SCANS);
			summary.put("scoringReady", failedStripes == 0);
			summary.put("scoringIneligibleStripes", failedStripes);
			for (int i = 0; i < targets.size(); i++) {
				Target target = targets.get(i);
				Row row = target.row();
				String key = "target." + (i + 1) + ".";
				summary.put(key + "sequence", row.sequence());
				summary.put(key + "charge", row.charge());
				summary.put(key + "window", target.window().lower() + ":" + target.window().upper());
				summary.put(key + "scheduledMs2", sourceGrid.scans(target.window(), row.start(), row.stop()).size());
				if (row.hasMeasuredPeak()) {
					int count = maskGrid.scans(target.window(), row.peakStart(), row.peakStop()).size();
					summary.put(key + "measuredPeakMs2", count);
					summary.put(key + "measuredPeakHasSixMs2", count >= 6);
				} else {
					summary.put(key + "measuredPeakMs2", "unavailable");
					summary.put(key + "measuredPeakHasSixMs2", "unavailable");
				}
			}
		} finally {
			reopened.close();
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
