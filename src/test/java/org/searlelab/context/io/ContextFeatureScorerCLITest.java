package org.searlelab.context.io;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import edu.washington.gs.maccoss.encyclopedia.datastructures.parameters.InstrumentSpecificSearchParameters;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;

public class ContextFeatureScorerCLITest {
	@Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void parsesCustomInputPrefix() {
		Map<String, String> arguments = ContextFeatureScorerCLI.parseArguments(new String[] { "--library", "test.elib",
				"--fasta", "test.fasta", "--dia-folder", "inputs", "--input-prefix", "_bootstrap" });

		assertEquals("_bootstrap", arguments.get("--input-prefix"));
	}

	@Test
	public void rejectsDuplicateInputPrefix() {
		IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
				() -> ContextFeatureScorerCLI.parseArguments(
						new String[] { "--input-prefix", "_masked", "--input-prefix", "_bootstrap" }));

		assertEquals("Argument was supplied more than once: --input-prefix", error.getMessage());
	}

	@Test
	public void predictionStoreOptionsDefaultToTheBesideTheRunStore() throws Exception {
		ContextFeatureScorer.Options defaults = ContextFeatureScorerCLI.scoringOptions(Map.of());
		assertNull(defaults.predictionStore());
		assertFalse(defaults.clearStaleStoreLock());
		File runs = temporaryFolder.newFolder("runs");
		String baseName = new File(runs, "sample").getAbsolutePath();
		assertEquals(new File(runs, "prediction-cache"), ContextFeatureScorer.predictionStoreDirectory(baseName, defaults));

		File shared = new File(temporaryFolder.getRoot(), "shared-store");
		ContextFeatureScorer.Options override = ContextFeatureScorerCLI.scoringOptions(ContextFeatureScorerCLI.parseArguments(
				new String[] { "--prediction-store", shared.getPath(), "--clear-stale-store-lock", "true" }));
		assertEquals(shared, override.predictionStore());
		assertTrue(override.clearStaleStoreLock());
		assertEquals(shared.getAbsoluteFile(), ContextFeatureScorer.predictionStoreDirectory(baseName, override));
	}

	@Test
	public void positionalFeaturesCommandKeepsDefaultsAndAcceptsScoringFlags() throws Exception {
		assertEquals(ContextFeatureScorer.Options.defaults(), ContextFeatureScorer.positionalOptions(new String[0]));
		File shared = temporaryFolder.newFolder("shared-store");
		ContextFeatureScorer.Options options = ContextFeatureScorer.positionalOptions(new String[] { "--prediction-store",
				shared.getPath(), "--clear-stale-store-lock", "true", "--prediction-nce", "30" });
		assertEquals(shared, options.predictionStore());
		assertTrue(options.clearStaleStoreLock());
		assertEquals(30, options.predictionNce());
		IllegalArgumentException folderOnly = assertThrows(IllegalArgumentException.class,
				() -> ContextFeatureScorer.positionalOptions(new String[] { "--dia-folder", "runs" }));
		assertEquals("Unsupported option for features: --dia-folder", folderOnly.getMessage());
	}

	@Test
	public void rejectsInvalidPredictionStoreOptions() throws Exception {
		File notADirectory = temporaryFolder.newFile("store.txt");
		IllegalArgumentException fileStore = assertThrows(IllegalArgumentException.class,
				() -> ContextFeatureScorerCLI.scoringOptions(Map.of("--prediction-store", notADirectory.getPath())));
		assertTrue(fileStore.getMessage().contains("must be a directory"));
		IllegalArgumentException flag = assertThrows(IllegalArgumentException.class,
				() -> ContextFeatureScorerCLI.scoringOptions(Map.of("--clear-stale-store-lock", "yes")));
		assertEquals("--clear-stale-store-lock must be true or false.", flag.getMessage());
	}

	@Test
	public void propagatesAllAnalyzerPresetsAndAliasesToSearchParameters() {
		assertAnalyzer(InstrumentSpecificSearchParameters.OrbitrapOrbitrap, "10.0 PPM", "10.0 PPM",
				"Orbitrap/Orbitrap", "oRbItRaP", "Orbi", "OT");
		assertAnalyzer(InstrumentSpecificSearchParameters.IontrapIontrap, "0.4 AMU", "0.4 AMU",
				"Iontrap/Iontrap", "Iontrap", "LIT", "iT");
		assertAnalyzer(InstrumentSpecificSearchParameters.OrbitrapIontrap, "10.0 PPM", "0.4 AMU",
				"Orbitrap/Iontrap", "OrbitrapIontrap", "OT/IT");
		assertAnalyzer(InstrumentSpecificSearchParameters.IontrapOrbitrap, "0.4 AMU", "10.0 PPM",
				"Iontrap/Orbitrap", "IontrapOrbitrap");
		assertAnalyzer(InstrumentSpecificSearchParameters.OrbitrapAstral, "10.0 PPM", "10.0 PPM",
				"Orbitrap/Astral", "Astral");
		assertAnalyzer(InstrumentSpecificSearchParameters.ToF, "25.0 PPM", "25.0 PPM", "tof");

		var defaults = SearchParameterParser.getDefaultParametersObject();
		assertEquals(defaults.toParameterMap(), ContextFeatureScorer.searchParameters(null).toParameterMap());
		assertThrows(IllegalArgumentException.class, () -> ContextFeatureScorer.positionalOptions(
				new String[] {"--analyzer", "unsupported"}));
	}

	@Test
	public void reportsMismatchedOrUnrecognizedLibraryAnalyzer() {
		var analyzer = ContextFeatureScorer.parseAnalyzer("Orbitrap/Iontrap");
		assertNull(ContextFeatureScorer.analyzerDiagnostic(analyzer, null));
		assertNull(ContextFeatureScorer.analyzerDiagnostic(analyzer, " "));
		assertNull(ContextFeatureScorer.analyzerDiagnostic(analyzer, "OT/IT"));
		assertNull(ContextFeatureScorer.analyzerDiagnostic(null, "Iontrap"));
		String mismatch = ContextFeatureScorer.analyzerDiagnostic(analyzer, "Iontrap");
		assertTrue(mismatch, mismatch.contains("Iontrap/Iontrap"));
		assertTrue(mismatch, mismatch.contains("Using Orbitrap/Iontrap for feature extraction"));
		String mixed = ContextFeatureScorer.analyzerDiagnostic(analyzer, "Iontrap/Iontrap|ToF");
		assertTrue(mixed, mixed.contains("cannot compare"));
	}

	private static void assertAnalyzer(InstrumentSpecificSearchParameters expected, String precursor,
			String fragment, String... names) {
		for (String name : names) {
			String[] args = {"--analyzer", name};
			var options = ContextFeatureScorer.positionalOptions(args);
			assertEquals(expected, options.analyzer());
			assertEquals(options, ContextFeatureScorerCLI.scoringOptions(ContextFeatureScorerCLI.parseArguments(args)));
			var params = ContextFeatureScorer.searchParameters(options.analyzer());
			assertEquals(expected, params.getInstrument());
			assertEquals(precursor, params.getPrecursorTolerance().toString());
			assertEquals(fragment, params.getFragmentTolerance().toString());
			assertEquals(SearchParameterParser.getDefaultParametersObject().getLibraryFragmentTolerance().toString(),
					params.getLibraryFragmentTolerance().toString());
		}
	}
}
