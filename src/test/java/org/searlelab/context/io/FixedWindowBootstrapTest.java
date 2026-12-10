package org.searlelab.context.io;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.searlelab.context.io.BootstrapLibraryMetadata.Row;
import org.searlelab.context.io.FixedWindowGrid.MassWindow;
import org.searlelab.context.io.FixedWindowGrid.Scan;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Status;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Target;
import org.searlelab.msrawjava.io.encyclopedia.EncyclopeDIAFile;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;
import org.searlelab.msrawjava.model.WindowData;

public class FixedWindowBootstrapTest {
	@Rule public TemporaryFolder temporary = new TemporaryFolder();

	@Test
	public void validatesOptionsAndResolvesBuffer() throws Exception {
		var options = BootstrapOptions.parseNamed(new String[] {"library", "dia", "--window-mode", "fixed",
				"--output-directory", "output"});
		assertNull(options.maxConcurrentPeptides());
		assertNull(options.rtBufferSeconds());
		assertEquals(100, options.peptides());
		assertThrows(IllegalArgumentException.class, () -> BootstrapOptions.parseNamed(new String[] {
				"library", "dia", "--window-mode", "fixed", "--output-directory", "output", "--rt-buffer", "NaN"}));
		assertThrows(IllegalArgumentException.class, () -> BootstrapOptions.parseNamed(new String[] {
				"library", "dia", "--window-mode", "fixed", "--output-directory", "output", "--mz-half-window", "1"}));
		assertEquals(30, WindowAwareBootstrapRun.resolveBuffer(30.0, 25.0, 6600.0, 1800).seconds(), 0);
		assertEquals(25, WindowAwareBootstrapRun.resolveBuffer(null, 25.0, 6600.0, 1800).seconds(), 0);
		assertEquals(165, WindowAwareBootstrapRun.resolveBuffer(null, null, 6600.0, 1800).seconds(), 0);
		assertEquals(45, WindowAwareBootstrapRun.resolveBuffer(null, null, null, 1800).seconds(), 0);
		assertNull(BootstrapLibraryMetadata.positiveMetadataNumber("NaN"));
	}

	@Test
	public void choosesExactContainingWindowAndCountsSharedSchedules() {
		MassWindow first = new MassWindow(499, 501);
		MassWindow second = new MassWindow(500, 502);
		var grid = new FixedWindowGrid(Map.of(first, new ArrayList<>(List.of(new Scan(1, 0, 70))),
				second, new ArrayList<>(List.of(new Scan(2, 1, 130)))));
		assertEquals(first, grid.place(row("EDGE", 499, 100, 95, 105)));
		assertEquals(first, grid.place(row("TIE", 500.5, 100, 95, 105)));
		assertEquals(second, grid.place(row("TZ", 501, 100, Double.NaN, Double.NaN)));
		assertNull(grid.place(row("GAP", 502.1, 100, 95, 105)));
		assertNull(grid.place(row("LATE", 499.5, 200, 195, 205)));
		Row left = row("L", 500, 100, 95, 105);
		Row right = row("R", 500, 160, 155, 165);
		var schedule = new WindowAwareBootstrapSelection.Schedule();
		schedule.change(left, 1);
		schedule.change(right, 1);
		assertEquals(2, schedule.peak());
		assertEquals(1, WindowAwareBootstrapSelection.maxConcurrentTargetWindows(
				List.of(new Target(left, first), new Target(right, first))));
		assertEquals(2, WindowAwareBootstrapSelection.maxConcurrentTargetWindows(
				List.of(new Target(left, first), new Target(right, second))));
	}

	@Test
	public void replacesFailedPlacementWithAnotherRowForSameSequence() {
		var window = new MassWindow(499, 501);
		var grid = new FixedWindowGrid(Map.of(window, new ArrayList<>(
				List.of(new Scan(1, 0, 100), new Scan(2, 0, 300)))));
		var blocked = row("TARGET", 500, 100, 95, 105);
		var feasible = row("TARGET", 500, 300, 295, 305);
		var trap = row("TRAP", 500, 140, 135, 145);
		var options = new BootstrapOptions(null, 1, 1, 0.5, 1, Path.of("output"), 0.0);
		var selection = new WindowAwareBootstrapSelection(options, List.of(blocked, feasible, trap), grid, 0);
		boolean replaced = false;
		for (int seed = 1; seed <= 12; seed++) {
			var result = selection.select(seed);
			assertEquals(Status.COMPLETE, result.status());
			assertEquals(feasible, result.targets().get(0).row());
			replaced |= (int) result.diagnostics().get("assignmentAttempts") > 1;
		}
		assertTrue(replaced);
		var impossible = new WindowAwareBootstrapSelection(options, List.of(blocked, trap), grid, 0);
		assertEquals(Status.TARGET_SEARCH_LIMIT_REACHED, impossible.select(1).status());
	}

	@Test
	public void reconsidersPlacementWhenConflictingTargetIsRemoved() {
		var window = new MassWindow(499, 501);
		var grid = new FixedWindowGrid(Map.of(window, new ArrayList<>(
				List.of(new Scan(1, 0, 100), new Scan(2, 0, 200), new Scan(3, 0, 400)))));
		var early = row("EARLY", 500, 100, Double.NaN, Double.NaN);
		var blocker = row("BLOCKER", 500, 200, Double.NaN, Double.NaN);
		var late = row("LATE", 500, 400, Double.NaN, Double.NaN);
		var rows = List.of(early, blocker, late, row("TRAP1", 500, 240, 235, 245),
				row("TRAP2", 500, 245, 240, 250));
		var options = new BootstrapOptions(null, 1, 2, 0.5, 1, Path.of("output"), 0.0);
		// Seed one initially draws BLOCKER and LATE. Only BLOCKER overlaps the traps.
		var result = new WindowAwareBootstrapSelection(options, rows, grid, 0).select(1);
		assertEquals(Status.COMPLETE, result.status());
		assertTrue((int) result.diagnostics().get("assignmentAttempts") > 1);
		assertEquals(Set.of(new Target(early, window), new Target(late, window)), Set.copyOf(result.targets()));
	}

	@Test
	public void reassignsSharedSequenceAndDistinguishesLimits() {
		var first = new Target(row("FIRST", 500.4, 100, 95, 105), new MassWindow(499, 501));
		var second = new Target(row("SECOND", 500.6, 200, 195, 205), new MassWindow(500, 502));
		var alternative = row("ALTERNATIVE", 499.0, 400, 390, 410);
		var shared = row("SHARED", 500.5, 400, 390, 410);
		var scheduledTouch = row("SCHEDULED", 500.7, 285, 400, 410);
		var measuredTouch = row("MEASURED", 500.8, 400, 255, 260);
		var targets = List.of(first, second);
		var excluded = Set.of("FIRST", "SECOND");
		var rows = List.of(alternative, shared, scheduledTouch, measuredTouch);
		var result = WindowAwareEntrapmentMatcher.assign(targets, excluded, rows, 1, 25, 100);
		assertEquals(Status.COMPLETE, result.status());
		assertEquals(List.of(List.of(alternative), List.of(shared)), result.assignments());
		assertTrue(result.fixedOverlap() > 0);
		assertTrue(result.measuredOverlap() > 0);
		assertEquals(Status.NO_COMPLETE_MATCHING_FOR_TARGET_SET,
				WindowAwareEntrapmentMatcher.assign(targets, excluded, List.of(shared), 1, 25, 100).status());
		assertEquals(Status.SEARCH_LIMIT_REACHED,
				WindowAwareEntrapmentMatcher.assign(targets, excluded, rows, 1, 25, 1).status());
	}

	@Test
	public void exactMaskDeduplicatesSharedSchedulesAndReportsScorerReadback() throws Exception {
		Path root = temporary.newFolder().toPath();
		Path input = root.resolve("source.dia");
		Path output = root.resolve("mask.dia");
		MassWindow first = new MassWindow(499.4, 501.4);
		MassWindow second = new MassWindow(500, 502);
		writeAcquisition(input, first, second);
		// The production reader exposes float RT. This fixture verifies exact persisted RT survives the copy.
		try (var sql = DriverManager.getConnection("jdbc:sqlite:" + input); var statement = sql.createStatement()) {
			statement.executeUpdate("UPDATE spectra SET ScanStartTime=81.000000033 WHERE SpectrumIndex=1");
		}
		var targets = List.of(new Target(row("FIRST", 499.8, 100, 80, 90), first),
				new Target(row("SHARED", 499.9, 110, Double.NaN, Double.NaN), first),
				new Target(row("SECOND", 501.8, 210, 205, 215), second));
		var source = new EncyclopeDIAFile();
		try {
			source.openFile(input.toFile());
			var grid = FixedWindowGrid.read(source);
			var stats = WindowAwareBootstrapRun.writeMask(source, grid, targets, "source.dia", output);
			Map<String, Object> summary = new HashMap<>();
			WindowAwareBootstrapRun.verifyMask(output, stats, grid, targets, summary);
			assertEquals(11, stats.fragmentCount());
			assertEquals(2, stats.fractionCount());
			assertEquals(5, summary.get("target.1.scheduledMs2"));
			assertEquals(5, summary.get("target.1.measuredPeakMs2"));
			assertFalse((Boolean) summary.get("target.1.measuredPeakHasSixMs2"));
			assertEquals("unavailable", summary.get("target.2.measuredPeakMs2"));
			assertEquals(6, summary.get("target.3.measuredPeakMs2"));
			assertTrue((Boolean) summary.get("target.3.measuredPeakHasSixMs2"));
			assertEquals(11, summary.get("stripe.1.midpointQueryMs2"));
			assertEquals(11, summary.get("stripe.2.midpointQueryMs2"));
			assertTrue((Boolean) summary.get("scoringReady"));
		} finally {
			source.close();
		}
	}

	@Test
	public void fixedCliMasksTargetsButNotEntrapments() throws Throwable {
		Path root = temporary.newFolder().toPath();
		Path input = root.resolve("source.dia");
		Path library = root.resolve("library.elib");
		Files.copy(Path.of(getClass().getResource("IL2_and_IL15_Combo.elib").toURI()), library);
		try (var sql = DriverManager.getConnection("jdbc:sqlite:" + library); var statement = sql.createStatement()) {
			statement.executeUpdate("DELETE FROM entries WHERE rowid > 3");
			statement.executeUpdate("""
					UPDATE entries SET PrecursorCharge=2, PrecursorMz=499.8, PeptideModSeq='ACDEFGK',
						PeptideSeq='ACDEFGK', RTInSeconds=100, RTInSecondsStart=80, RTInSecondsStop=90 WHERE rowid IN (1, 2)
					""");
			statement.executeUpdate("""
					UPDATE entries SET PrecursorCharge=2, PrecursorMz=501.3, PeptideModSeq='QRSTVWYK',
						PeptideSeq='QRSTVWYK', RTInSeconds=400, RTInSecondsStart=390, RTInSecondsStop=410 WHERE rowid=3
					""");
			statement.executeUpdate("DELETE FROM metadata WHERE Key='-expectedPeakWidth'");
			statement.executeUpdate("INSERT INTO metadata (Key, Value) VALUES ('-expectedPeakWidth', '25')");
		}
		writeAcquisition(input, new MassWindow(499.4, 501.4), new MassWindow(500, 502));
		Path out = root.resolve("out");
		TargetedBootstrapperCLI.main(new String[] {library.toString(), input.toString(), "--window-mode", "fixed",
				"--peptides", "1", "--output-directory", out.toString()});
		var assay = Files.readAllLines(out.resolve("source_masked1_assay.txt"));
		assertEquals(3, assay.size());
		assertTrue(assay.get(1).startsWith("ACDEFGK\t"));
		assertTrue(assay.get(1).endsWith("\tfalse"));
		assertTrue(assay.get(2).startsWith("QRSTVWYK\t"));
		assertTrue(assay.get(2).endsWith("\ttrue"));
		String summary = Files.readString(out.resolve("source_masked1_run_summary.tsv"));
		assertTrue(summary.contains("rtBufferSource\tlibrary_expected_peak_width"));
		assertTrue(summary.contains("maxConcurrentTargetWindows\t1"));
		assertTrue(summary.contains("scoringReady\tfalse"));
		assertTrue(summary.contains("retainedMS2\t5"));
		assertEquals(2, Files.readAllLines(out.resolve("source_masked1_entrapment_assignments.tsv")).size());
		Path repeat = root.resolve("repeat");
		TargetedBootstrapperCLI.main(new String[] {library.toString(), input.toString(), "--window-mode", "fixed",
				"--peptides", "1", "--output-directory", repeat.toString()});
		for (String suffix : List.of("assay.txt", "entrapment_assignments.tsv", "assay.dia")) {
			String filename = "source_masked1_" + suffix;
			assertEquals(filename, -1, Files.mismatch(out.resolve(filename), repeat.resolve(filename)));
		}
	}

	private static Row row(String sequence, double mz, double center, double start, double stop) {
		return BootstrapLibraryMetadata.row(sequence, mz, 2, center, start, stop, 30);
	}

	// Generated fixture with two intersecting mass windows, shared schedules and two acquisition fractions.
	@Test
	public void sharesScorerRangeAcrossExactFractionWindows() throws Exception {
		var first = new MassWindow(499.4769592285156, 501.4773864746094);
		var second = new MassWindow(499.4773864746094, 501.47784423828125);
		Path root = temporary.newFolder().toPath();
		Path input = root.resolve("source.dia");
		writeAcquisition(input, first, second);
		var source = new EncyclopeDIAFile();
		try {
			source.openFile(input.toFile());
			var grid = FixedWindowGrid.read(source);
			var targets = List.of(new Target(row("FIRST", 500, 83, 81, 85), first),
					new Target(row("SECOND", 500, 207, 205, 210), second));
			Path mask = root.resolve("mask.dia");
			var stats = WindowAwareBootstrapRun.writeMask(source, grid, targets, "source.dia", mask);
			assertEquals(2, stats.scans().size());
			assertEquals(1, stats.ranges().size());
			assertEquals(Set.of(0), stats.scans().get(first).stream().map(Scan::fraction).collect(java.util.stream.Collectors.toSet()));
			assertEquals(Set.of(1), stats.scans().get(second).stream().map(Scan::fraction).collect(java.util.stream.Collectors.toSet()));
			Map<String, Object> summary = new HashMap<>();
			WindowAwareBootstrapRun.verifyMask(mask, stats, grid, targets, summary);
			assertEquals(11, summary.get("stripe.1.midpointQueryMs2"));
			assertEquals(true, summary.get("scoringReady"));
		} finally {
			source.close();
		}
	}

	private static void writeAcquisition(Path output, MassWindow first, MassWindow second) throws Exception {
		var dia = new EncyclopeDIAFile();
		try {
			dia.openFile();
			var ranges = new HashMap<Range, WindowData>();
			Range firstRange = new Range(first.lower(), first.upper());
			Range secondRange = new Range(second.lower(), second.upper());
			ranges.put(firstRange, new WindowData(1, 5));
			boolean shared = ranges.putIfAbsent(secondRange, new WindowData(1, 6)) != null;
			dia.setRanges(ranges);
			ArrayList<FragmentScan> scans = new ArrayList<>();
			for (int i = 0; i < 5; i++) {
				scans.add(fragment(i + 1, shared ? 0 : i % 2, 81 + i, first));
			}
			for (int i = 0; i < 6; i++) {
				scans.add(fragment(i + 10, shared ? 1 : i % 2, 205 + i, second));
			}
			dia.addStripe(scans);
			dia.saveAsFile(output.toFile());
		} finally {
			dia.close();
		}
	}

	private static FragmentScan fragment(int id, int fraction, float time, MassWindow window) {
		return new FragmentScan("scan=" + id, "precursor", id, (window.lower() + window.upper()) / 2, time, fraction, 5f,
				window.lower(), window.upper(), new double[] {110}, new float[] {2}, null, (byte) 2, 1, 1);
	}
}
