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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.searlelab.context.io.BootstrapLibraryMetadata.Exclusion;
import org.searlelab.context.io.BootstrapLibraryMetadata.Row;
import org.searlelab.context.io.BootstrapOptions.WindowMode;
import org.searlelab.context.io.FixedWindowGrid.MassWindow;
import org.searlelab.context.io.FixedWindowGrid.Scan;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Status;
import org.searlelab.context.io.WindowAwareBootstrapSelection.Target;
import org.searlelab.context.xic.AssayCandidateTracker;
import org.searlelab.context.xic.AssayIdentityResolver;
import org.searlelab.msrawjava.io.encyclopedia.EncyclopeDIAFile;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;
import org.searlelab.msrawjava.model.WindowData;

import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryFile;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;

public class WindowAwareBootstrapTest {
	private static final String CANONICAL_TARGET = "[+42.010565]AETLEFNDVYQEVK";
	private static final String EXPORTED_TARGET = "A[+42.010565]ETLEFNDVYQEVK";

	@Rule
	public TemporaryFolder temporary = TemporaryFolder.builder().assureDeletion().build();

	@Test
	public void parsesExplicitModeAndRejectsAmbiguousArguments() {
		BootstrapOptions options = parse("--window-mode", "m1-edge03", "--max-concurrent-peptides", "12",
				"--output-directory", "results");
		assertEquals(WindowMode.M1_EDGE03, options.mode());
		assertEquals(12, options.maxConcurrentPeptides());
		assertEquals(25000, options.maxTargetDraws());
		assertEquals(100, options.maxAssignmentAttempts());
		assertEquals(200000, options.maxMatchingWork());
		assertThrows(IllegalArgumentException.class, () -> parse("--seeds", "5"));
		assertThrows(IllegalArgumentException.class, () -> parse("--window-mode", "m1"));
		assertThrows(IllegalArgumentException.class, () -> parse("--window-mode", "m1", "--window-mode", "m1-edge03"));
		assertThrows(IllegalArgumentException.class, () -> parse("5", "--window-mode", "m1"));
		assertThrows(IllegalArgumentException.class, () -> parse("--window-mode", "m1", "--mz-half-window", "1"));
		assertThrows(IllegalArgumentException.class, () -> parse("--window-mode", "m1", "--output-directory", "results",
				"--max-concurrent-peptides", "0"));
		assertThrows(IllegalArgumentException.class, () -> parse("--window-mode", "m1", "--output-directory", "results",
				"--max-concurrent-peptides", "1", "--rt-half-window-min", "NaN"));
	}

	@Test
	public void loadedRowsPreserveDuplicatesAndRawBoundsAndExcludeSearchDecoys() throws Exception {
		Path library = fixtureLibrary();
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + library);
				var sql = connection.createStatement()) {
			sql.executeUpdate("INSERT INTO entries SELECT * FROM entries WHERE rowid=1");
			sql.executeUpdate("UPDATE entries SET RTInSecondsStart=101, RTInSecondsStop=99 WHERE rowid=4");
			sql.executeUpdate("UPDATE entries SET RTInSecondsStart=NULL WHERE rowid=2");
			sql.executeUpdate("UPDATE entries SET RTInSecondsStart=350, RTInSecondsStop=360 WHERE rowid=3");
			sql.executeUpdate("INSERT INTO decoyentries SELECT entries.*, 'PEPTIDEK' FROM entries WHERE rowid=1");
		}
		List<Row> rows = BootstrapLibraryMetadata.load(library.toFile(), 30);
		assertEquals(4, rows.size());
		assertEquals(rows.get(0).sequence(), rows.get(3).sequence());
		assertNull(rows.get(0).exclusion());
		assertEquals(Exclusion.MISSING_OR_NONFINITE_BOUNDS, rows.get(1).exclusion());
		assertEquals(Exclusion.RT_OUTSIDE_OBSERVED_PEAK, rows.get(2).exclusion());
		assertEquals(Exclusion.NONPOSITIVE_WIDTH_PEAK, rows.get(3).exclusion());
		assertEquals(101.0, rows.get(3).peakStart(), 0.0);
		assertEquals(99.0, rows.get(3).peakStop(), 0.0);
	}

	@Test
	public void choosesExactStoredWindowsUsingIsotopeChargeAvailabilityAndTieOrder() {
		MassWindow low = new MassWindow(499.7, 501.1);
		MassWindow high = new MassWindow(499.7, 501.2);
		MassWindow absent = new MassWindow(499, 501);
		MassWindow edge = new MassWindow(499.8, 500.6);
		MassWindow isotopeEndpoint = new MassWindow(499.7, 500 + 1.00335 / 2);
		FixedWindowGrid grid = new FixedWindowGrid(Map.of(low, scans(new Scan(1, 0, 70), new Scan(2, 1, 130)),
				high, scans(new Scan(3, 1, 100)), absent, scans(new Scan(4, 0, 131))));
		assertEquals(low, grid.place(row("AK", 500, 2, 100, 70, 130), WindowMode.M1_EDGE03).window());
		assertEquals(2, grid.scans(low, 70, 130).size());
		assertEquals(Exclusion.PEAK_OUTSIDE_SCHEDULE,
				grid.place(row("AK", 500, 2, 100, 69.9, 130), WindowMode.M1).exclusion());
		FixedWindowGrid edges = new FixedWindowGrid(Map.of(edge, scans(new Scan(1, 0, 100))));
		assertEquals(edge, edges.place(row("AK", 500, 2, 100, 70, 130), WindowMode.M1).window());
		assertEquals(Exclusion.NO_ELIGIBLE_MASS_WINDOW,
				edges.place(row("AK", 500, 1, 100, 70, 130), WindowMode.M1).exclusion());
		assertEquals(Exclusion.NO_ELIGIBLE_MASS_WINDOW,
				edges.place(row("AK", 500, 2, 100, 70, 130), WindowMode.M1_EDGE03).exclusion());
		assertEquals(isotopeEndpoint, new FixedWindowGrid(Map.of(isotopeEndpoint, scans(new Scan(7, 0, 100))))
				.place(row("AK", 500, 2, 100, 70, 130), WindowMode.M1_EDGE03).window());
	}

	@Test
	public void countsTouchingSchedulesAndSharedWindowsAcrossFractions() {
		WindowAwareBootstrapSelection.Schedule schedule = new WindowAwareBootstrapSelection.Schedule();
		Row first = row("AK", 500, 2, 100, 80, 110);
		Row second = row("CK", 500, 2, 160, 150, 170);
		schedule.change(first, 1);
		schedule.change(second, 1);
		assertEquals(2, schedule.peak());
		schedule.change(first, -1);
		assertEquals(1, schedule.peak());

		MassWindow window = new MassWindow(499, 501);
		FixedWindowGrid grid = new FixedWindowGrid(Map.of(window, scans(new Scan(1, 0, 100), new Scan(2, 1, 160))));
		var limited = new WindowAwareBootstrapSelection(options(WindowMode.M1, 1, 2, 0, null, 100),
				List.of(first, second), grid).select(1);
		assertEquals(Status.TARGET_SEARCH_LIMIT_REACHED, limited.status());
		assertEquals(1, limited.targets().size());
		var complete = new WindowAwareBootstrapSelection(options(WindowMode.M1, 2, 2, 0, null, 100),
				List.of(first, second), grid).select(1);
		assertEquals(Status.COMPLETE, complete.status());
		assertEquals(2, complete.diagnostics().get("peakConcurrentPeptides"));
	}

	@Test
	public void reassignsClosestSharedCandidateAndDistinguishesBudgetFromFailure() {
		Target first = target("AK", 500, 100);
		Target second = target("CK", 500.7, 100);
		Row privateToFirst = row("DK", 499.6, 2, 400, 391, 410);
		Row shared = row("EK", 500.25, 2, 400, 391, 410);
		var complete = WindowAwareEntrapmentMatcher.assign(List.of(first, second), Set.of("AK", "CK"),
				List.of(privateToFirst, shared), 1, 100);
		assertEquals(Status.COMPLETE, complete.status());
		assertEquals(List.of(List.of(privateToFirst), List.of(shared)), complete.assignments());
		assertEquals(Status.SEARCH_LIMIT_REACHED, WindowAwareEntrapmentMatcher.assign(List.of(first, second),
				Set.of("AK", "CK"), List.of(privateToFirst, shared), 1, 1).status());
		var impossible = WindowAwareEntrapmentMatcher.assign(List.of(first, second), Set.of("AK", "CK"),
				List.of(shared), 1, 100);
		assertEquals(Status.NO_COMPLETE_MATCHING_FOR_TARGET_SET, impossible.status());
		assertEquals(List.of(1), impossible.unfilled());
	}

	@Test
	public void findsMaximumAssignmentsOnAllThreeByThreeGraphs() {
		List<Target> targets = List.of(target("AK", 500, 100), target("CK", 600, 100), target("DK", 700, 100));
		String[] sequences = {"EK", "FK", "GK"};
		for (int graph = 0; graph < (1 << 9); graph++) {
			List<Row> edges = new ArrayList<>();
			for (int target = 0; target < 3; target++) {
				for (int candidate = 0; candidate < 3; candidate++) {
					if ((graph & (1 << (3 * target + candidate))) != 0) {
						edges.add(row(sequences[candidate], targets.get(target).row().mz(), 2, 400, 390, 410));
					}
				}
			}
			for (int quota = 1; quota <= 2; quota++) {
				var result = WindowAwareEntrapmentMatcher.assign(targets, Set.of("AK", "CK", "DK"), edges, quota, 1000);
				assertEquals("graph " + graph + ", quota " + quota, exhaustiveMax(graph, quota),
						result.assignments().stream().mapToInt(List::size).sum());
			}
		}
	}

	private static int exhaustiveMax(int graph, int quota) {
		int max = 0;
		// Each of three candidate sequences is unused (0) or assigned to one of three targets (1–3).
		for (int mapping = 0; mapping < 64; mapping++) {
			int[] loads = new int[3];
			int assigned = 0;
			boolean valid = true;
			for (int candidate = 0; candidate < 3; candidate++) {
				int target = ((mapping >>> (2 * candidate)) & 3) - 1;
				if (target >= 0) {
					valid &= (graph & (1 << (3 * target + candidate))) != 0 && ++loads[target] <= quota;
					assigned++;
				}
			}
			if (valid) {
				max = Math.max(max, assigned);
			}
		}
		return max;
	}

	@Test
	public void checksBothEntrapmentIntervalsAgainstEveryTargetWithClosedGuards() {
		Target first = target("AK", 500, 1800);
		Target second = target("CK", 500, 2200);
		Row fixed = row("DK", 500.0, 2, 1875, 1860, 1880);
		Row measured = row("EK", 500.1, 2, 1880, 1845, 1890);
		Row secondOverlap = row("FK", 500.2, 2, 2180, 2170, 2200);
		Row broadSeparated = row("GK", 500.5, 2, 2020, 1950, 2030);
		Row wrongCharge = row("HK", 500.49, 3, 2020, 2010, 2030);
		var result = WindowAwareEntrapmentMatcher.assign(List.of(first, second), Set.of("AK", "CK"),
				List.of(fixed, measured, secondOverlap, wrongCharge, broadSeparated), 1, 100);
		assertEquals(Status.NO_COMPLETE_MATCHING_FOR_TARGET_SET, result.status());
		assertEquals(List.of(broadSeparated), result.assignments().get(0));
		assertEquals(2, result.fixedOverlap());
		assertEquals(2, result.measuredOverlap());
		assertEquals(1, result.bothOverlaps());
	}

	@Test
	public void writesExactRecordedScansAndKeepsMaskIndependentOfEntrapments() throws Throwable {
		Path library = fixtureLibrary();
		Path input = temporary.getRoot().toPath().resolve("fixture.dia");
		double lower = 499.7;
		double upper = 501.0000000123;
		writeAcquisition(input, lower, upper);
		byte[] sourceBytes = Files.readAllBytes(input);
		Path m1 = input.resolveSibling("m1");
		Path edge = input.resolveSibling("edge");
		TargetedBootstrapperCLI.main(new String[] {library.toString(), input.toString(), "--window-mode", "m1",
				"--max-concurrent-peptides", "1", "--peptides", "1", "--entrapments-per-target", "0",
				"--output-directory", m1.toString()});
		new TargetedBootstrapper().execute(library.toString(), input.toString(),
				options(WindowMode.M1_EDGE03, 1, 1, 1, edge, 100));
		Path first = m1.resolve("fixture_masked1_assay.dia");
		Path second = edge.resolve("fixture_masked1_assay.dia");
		assertEquals(-1, Files.mismatch(first, second));
		assertTrue(java.util.Arrays.equals(sourceBytes, Files.readAllBytes(input)));
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + second);
				var sql = connection.createStatement();
				var rows = sql.executeQuery("SELECT SpectrumIndex,Fraction,ScanStartTime,IsolationWindowLower,IsolationWindowUpper FROM spectra ORDER BY SpectrumIndex")) {
			for (int id = 1; id <= 2; id++) {
				assertTrue(rows.next());
				assertEquals(id, rows.getInt(1));
				assertEquals(id - 1, rows.getInt(2));
				assertEquals(id == 1 ? 70.0 : 130.0, rows.getDouble(3), 0);
				assertEquals(lower, rows.getDouble(4), 0);
				assertEquals(upper, rows.getDouble(5), 0);
			}
			assertFalse(rows.next());
		}
		var assignments = Files.readAllLines(edge.resolve("fixture_masked1_entrapment_assignments.tsv"));
		assertEquals(2, assignments.size());
		assertEquals(EXPORTED_TARGET, assignments.get(1).split("\t")[1]);
		checkScoringRowIdentities(library, edge.resolve("fixture_masked1_assay.txt"));
		assertTrue(Files.readString(edge.resolve("fixture_masked1_run_summary.tsv")).contains("status\tCOMPLETE"));
		assertThrows(java.io.IOException.class, () -> new TargetedBootstrapper().execute(library.toString(), input.toString(),
				options(WindowMode.M1_EDGE03, 1, 1, 1, edge, 100)));
		Path failed = input.resolveSibling("failed");
		assertThrows(java.io.IOException.class, () -> new TargetedBootstrapper().execute(library.toString(), input.toString(),
				options(WindowMode.M1, 1, 1, 1, failed, 1)));
		try (var files = Files.list(failed)) {
			assertEquals(List.of("fixture_masked1_run_summary.tsv"), files.map(p -> p.getFileName().toString()).toList());
		}
		assertTrue(Files.readString(failed.resolve("fixture_masked1_run_summary.tsv")).contains("status\tSEARCH_LIMIT_REACHED"));

		// The same draw limit is enough for seeds 1 and 2 and insufficient for seed 3.
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + library);
				var sql = connection.createStatement()) {
			sql.executeUpdate("UPDATE entries SET RTInSeconds=101, RTInSecondsStart=95, RTInSecondsStop=106 WHERE rowid=2");
		}
		Path mixed = input.resolveSibling("mixed");
		var mixedOptions = new BootstrapOptions(WindowMode.M1, 1, 3, 1, 0.5, 0, mixed, 1, 5, 100);
		assertThrows(java.io.IOException.class, () -> new TargetedBootstrapper().execute(library.toString(), input.toString(),
				mixedOptions));
		assertTrue(Files.exists(mixed.resolve("fixture_masked1_assay.dia")));
		assertTrue(Files.exists(mixed.resolve("fixture_masked2_assay.dia")));
		assertFalse(Files.exists(mixed.resolve("fixture_masked3_assay.dia")));
		assertTrue(Files.readString(mixed.resolve("fixture_masked3_run_summary.tsv"))
				.contains("status\tTARGET_SEARCH_LIMIT_REACHED"));
	}

	private static void checkScoringRowIdentities(Path library, Path assay) throws Exception {
		var parameters = SearchParameterParser.getDefaultParametersObject();
		var source = new LibraryFile();
		try {
			source.openFile(library.toFile());
			var resolver = new AssayIdentityResolver(source.getUniqueTargetPrecursorMetadata(), parameters.getAAConstants());
			var windows = IsolationWindowReader.parseMassList(assay.toString());
			var tracker = new AssayCandidateTracker(windows, parameters, resolver);
			assertEquals(2, tracker.rows().size());
			assertEquals(EXPORTED_TARGET, tracker.rows().get(0).window().getCompound());
			assertEquals(CANONICAL_TARGET, tracker.rows().get(0).correctedSequence());
			assertTrue(tracker.rows().get(1).window().isDecoy());
			for (var precursor : source.getAllEntries(false, parameters.getAAConstants())) {
				if (precursor.getPrecursorMZ() != 500.2) {
					assertEquals(1, tracker.matching(precursor).size());
				}
			}
		} finally {
			source.close();
		}
	}

	private Path fixtureLibrary() throws Exception {
		Path library = temporary.getRoot().toPath().resolve("library.elib");
		Files.copy(Path.of(Objects.requireNonNull(getClass().getResource("IL2_and_IL15_Combo.elib")).toURI()), library);
		try (var connection = DriverManager.getConnection("jdbc:sqlite:" + library);
				var sql = connection.createStatement()) {
			sql.executeUpdate("DELETE FROM entries WHERE rowid > 3");
			sql.executeUpdate("DELETE FROM decoyentries");
			sql.executeUpdate("""
					UPDATE entries SET PrecursorCharge=2, PrecursorMz=500, PeptideModSeq='%s',
						PeptideSeq='AETLEFNDVYQEVK', RTInSeconds=100, RTInSecondsStart=75, RTInSecondsStop=125 WHERE rowid=1
					""".formatted(CANONICAL_TARGET));
			sql.executeUpdate("""
					UPDATE entries SET PrecursorCharge=2, PrecursorMz=500.1, PeptideModSeq='ACDEFGK',
						PeptideSeq='ACDEFGK', RTInSeconds=300, RTInSecondsStart=255, RTInSecondsStop=315 WHERE rowid=2
					""");
			sql.executeUpdate("""
					UPDATE entries SET PrecursorCharge=2, PrecursorMz=500.2, PeptideModSeq='QRSTVWYK',
						PeptideSeq='QRSTVWYK', RTInSeconds=400, RTInSecondsStart=390, RTInSecondsStop=410 WHERE rowid=3
					""");
		}
		return library;
	}

	private static void writeAcquisition(Path output, double lower, double upper) throws Exception {
		EncyclopeDIAFile dia = new EncyclopeDIAFile();
		try {
			dia.openFile();
			dia.setRanges(new java.util.HashMap<>(Map.of(new Range(lower, upper), new WindowData(1, 3),
					new Range(499.8, 501.4), new WindowData(1, 1))));
			dia.addStripe(new ArrayList<>(List.of(fragment(1, 0, 70, lower, upper),
					fragment(2, 1, 130, lower, upper), fragment(3, 1, 131, lower, upper),
					fragment(4, 0, 100, 499.8, 501.4))));
			dia.saveAsFile(output.toFile());
		} finally {
			dia.close();
		}
	}

	private static FragmentScan fragment(int id, int fraction, float time, double lower, double upper) {
		return new FragmentScan("scan=" + id, "precursor", id, (lower + upper) / 2, time, fraction, 5f,
				lower, upper, new double[] {110, 120}, new float[] {2, 3}, null, (byte) 2, 100, 200);
	}

	private static BootstrapOptions parse(String... flags) {
		List<String> arguments = new ArrayList<>(List.of("library", "acquisition"));
		arguments.addAll(List.of(flags));
		return BootstrapOptions.parseNamed(arguments.toArray(String[]::new));
	}

	private static BootstrapOptions options(WindowMode mode, int cap, int peptides, int traps, Path output, int work) {
		return new BootstrapOptions(mode, cap, 1, peptides, 0.5, traps, output == null ? Path.of("unused") : output,
				100, 5, work);
	}

	private static Row row(String peptide, double mz, int charge, double center, double start, double stop) {
		return BootstrapLibraryMetadata.row(peptide, mz, charge, center, start, stop, 30);
	}

	private static Target target(String peptide, double mz, double center) {
		return new Target(row(peptide, mz, 2, center, center - 10, center + 10), new MassWindow(mz - 1, mz + 1));
	}

	private static ArrayList<Scan> scans(Scan... scans) {
		return new ArrayList<>(List.of(scans));
	}
}
