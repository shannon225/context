package org.searlelab.context.encyclopedia;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;

import edu.washington.gs.maccoss.encyclopedia.algorithms.AbstractScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.AbstractLibraryScoringTask;
import edu.washington.gs.maccoss.encyclopedia.algorithms.PSMScorer;
import edu.washington.gs.maccoss.encyclopedia.algorithms.TDCPeptideScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.library.EncyclopediaTwoJobData;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import edu.washington.gs.maccoss.encyclopedia.datastructures.AminoAcidConstants;
import edu.washington.gs.maccoss.encyclopedia.datastructures.PrecursorScanMap;
import edu.washington.gs.maccoss.encyclopedia.datastructures.SearchParameters;
import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryFile;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;
import edu.washington.gs.maccoss.encyclopedia.utils.Nothing;
import edu.washington.gs.maccoss.encyclopedia.utils.threading.EmptyProgressIndicator;

/** The existing small DIA fixture exercises real search workers without loading the predictor. */
public class EncyclopediaTwoWorkerFailureTest {
	@Rule public TemporaryFolder temporaryFolder = new TemporaryFolder();

	@Test
	public void failedWorkerFailsSearchWithOriginalCause() throws Exception {
		AtomicInteger submitted = new AtomicInteger();
		var parameters = SearchParameterParser.getDefaultParametersObject();
		var factory = new ContextEncyclopediaScoringFactory(parameters) {
			@Override public AbstractLibraryScoringTask getScoringTask(PSMScorer scorer,
					ArrayList<LibraryEntry> entries, ArrayList<FragmentScan> stripes, Range range,
					float duty, PrecursorScanMap precursors, BlockingQueue<AbstractScoringResult> queue) {
				if (submitted.getAndIncrement() != 0) return super.getScoringTask(scorer, entries, stripes, range, duty, precursors, queue);
				return new AbstractLibraryScoringTask(scorer, entries, stripes, precursors, queue, parameters) {
					@Override protected Nothing process() {
						throw new IllegalStateException("A4 deliberate scoring failure");
					}
				};
			}
		};
		try {
			search("failed", factory);
			fail("Expected the scoring-worker failure to stop feature generation");
		} catch (IOException expected) {
			assertTrue(expected.getMessage(), expected.getMessage().contains("Scoring worker failed"));
			Throwable cause = expected;
			while (cause.getCause() != null) cause = cause.getCause();
			assertTrue(cause.toString(), cause instanceof IllegalStateException);
			assertEquals("A4 deliberate scoring failure", cause.getMessage());
		}
		assertTrue("Other scoring tasks should have been submitted", submitted.get() > 1);
	}

	@Test
	public void successfulWorkersStillProduceFeatureRows() throws Exception {
		File features = search("successful", new ContextEncyclopediaScoringFactory(SearchParameterParser.getDefaultParametersObject()));
		try (var rows = Files.lines(features.toPath())) {
			assertTrue("Expected a header and scored features", rows.count() > 1);
		}
	}

	@Test
	public void writesHigherScoringDuplicateAndItsPairTogether() throws Exception {
		assertDuplicateWinner("higher", false, 9f);
		assertDuplicateWinner("higher-reversed", true, 9f);
		assertDuplicateWinner("lower", false, 1f);
		assertDuplicateWinner("tie", false, 2f);
		assertDuplicateWinner("tie-reversed", true, 2f);
	}

	private void assertDuplicateWinner(String name, boolean reversed, float secondScore) throws Exception {
		var parameters = SearchParameterParser.getDefaultParametersObject();
		var first = palindrome("library-a", parameters.getAAConstants());
		var second = palindrome("library-z", parameters.getAAConstants());
		var pairs = new SearchPairSidecar();
		File features = searchDuplicate(name, reversed ? List.of(second, first) : List.of(first, second),
				secondScore, pairs);
		File sidecar = new File(features + ".pairs.tsv");
		pairs.write(features, sidecar, new File("source.elib"), new File("run.dia"));
		SearchPairSidecar.requireMatches(features, sidecar);
		List<String> rows = Files.readAllLines(features.toPath());
		assertEquals(2, rows.size());
		int scoreColumn = Arrays.asList(rows.get(0).split("\t")).indexOf("primary");
		assertTrue(rows.get(0), scoreColumn >= 0);
		assertEquals(Math.max(2f, secondScore), Float.parseFloat(rows.get(1).split("\t")[scoreColumn]), 0f);
		assertTrue(rows.get(1), rows.get(1).endsWith(secondScore >= 2f ? "library-z" : "library-a"));
		List<String> metadata = Files.readAllLines(sidecar.toPath());
		assertEquals(2, metadata.size());
		String[] relation = metadata.get(1).split("\t");
		assertEquals(rows.get(1).split("\t")[0], relation[0]);
		assertEquals("PASTSAK|2", relation[4]);
		assertEquals(EncyclopediaTwo.generateDistinctDecoy(second, parameters).getPeptideModSeq() + "|2", relation[5]);
	}

	@Test
	public void reportsPairConflictForSameObservedFeature() throws Exception {
		var parameters = SearchParameterParser.getDefaultParametersObject();
		var first = palindrome("library-a", parameters.getAAConstants());
		var second = new LibraryEntry("library-z", new HashSet<>(), first.getPrecursorMZ(), (byte) 2,
				first.getPeptideModSeq(), 1, 10f, 1f, first.getMassArray(), first.getIntensityArray(),
				Optional.empty(), parameters.getAAConstants()) {
			@Override public LibraryEntry getDecoy(SearchParameters params) {
				return getEntryFromNewSequence("PASSATK", false, true, true, params).y;
			}
		};
		IOException failure = assertThrows(IOException.class,
				() -> searchDuplicate("conflict", List.of(first, second), 9f, new SearchPairSidecar()));
		assertTrue(failure.getMessage(), failure.getMessage().contains("Conflicting search-pair relations"));
		assertTrue(failure.getMessage(), failure.getMessage().contains("PASTSAK"));
	}

	private File searchDuplicate(String name, List<LibraryEntry> candidates, float secondScore, SearchPairSidecar pairs)
			throws Exception {
		var parameters = SearchParameterParser.getDefaultParametersObject();
		AtomicInteger scored = new AtomicInteger();
		var factory = new ContextEncyclopediaScoringFactory(parameters) {
			@Override public AbstractLibraryScoringTask getScoringTask(PSMScorer scorer,
					ArrayList<LibraryEntry> entries, ArrayList<FragmentScan> scans, Range range,
					float duty, PrecursorScanMap precursors, BlockingQueue<AbstractScoringResult> queue) {
				LibraryEntry entry = entries.get(0);
				assertEquals(2, entries.size());
				assertTrue(entries.get(1).isDecoy());
				assertTrue("A self-matching reversal reached the worker",
						!entry.getPeptideModSeq().equals(entries.get(1).getPeptideModSeq()));
				return new AbstractLibraryScoringTask(scorer, entries, scans, precursors, queue, parameters) {
					@Override protected Nothing process() {
						scored.incrementAndGet();
						float score = entry.getSource().equals("library-z") ? secondScore : 2f;
						var result = new TDCPeptideScoringResult();
						float[] features = new float[scorer.getAuxScoreNames(null).length];
						features[0] = score;
						result.addStripe(entry, score, features, 0f, 0f, scans.get(0));
						queue.add(result);
						return Nothing.NOTHING;
					}
				};
			}
		};
		LibraryFile library = new LibraryFile() {
			boolean provided;
			@Override public ArrayList<LibraryEntry> getEntries(Range range, boolean sqrt, AminoAcidConstants constants) {
				if (provided) return new ArrayList<>();
				provided = true;
				return new ArrayList<>(candidates);
			}
		};
		try {
			library.openFile(resource("/org/searlelab/context/io/IL2_and_IL15_Combo.elib"));
			File raw = resource("/org/searlelab/context/io/IL2A_GPFDIA_0combined_masked0_assay.dia");
			File fasta = resource("/org/searlelab/context/mprophet/mus_musculus_reviewed_uniprot.fasta");
			var job = new EncyclopediaTwoJobData(raw, fasta, library, library,
					new File(temporaryFolder.newFolder(name), "search"), factory);
			var reader = job.getDiaFileReader();
			try {
				EncyclopediaTwo.generatePairedFeatureFile(new EmptyProgressIndicator(false), library, job, reader, pairs);
			} finally {
				reader.close();
			}
			assertEquals(2, scored.get());
			return job.getPercolatorFiles().getInputTSV();
		} finally {
			library.close();
		}
	}

	private static LibraryEntry palindrome(String source, AminoAcidConstants constants) {
		String sequence = "PASTSAK";
		byte charge = 2;
		return new LibraryEntry(source, new HashSet<>(List.of(source)), constants.getChargedMass(sequence, charge),
				charge, sequence, 1, 10f, 1f, new double[] {250, 350}, new float[] {10, 5},
				Optional.empty(), constants);
	}

	private File search(String name, ContextEncyclopediaScoringFactory factory) throws Exception {
		LibraryFile library = new LibraryFile();
		try {
			library.openFile(resource("/org/searlelab/context/io/IL2_and_IL15_Combo.elib"));
			File raw = resource("/org/searlelab/context/io/IL2A_GPFDIA_0combined_masked0_assay.dia");
			File fasta = resource("/org/searlelab/context/mprophet/mus_musculus_reviewed_uniprot.fasta");
			var job = new EncyclopediaTwoJobData(raw, fasta, library, library,
					new File(temporaryFolder.newFolder(name), "search"), factory);
			var reader = job.getDiaFileReader();
			try {
				EncyclopediaTwo.generateFeatureFile(new EmptyProgressIndicator(false), library, job, reader,
						Optional.empty(), OptionalInt.empty());
			} finally {
				reader.close();
			}
			return job.getPercolatorFiles().getInputTSV();
		} finally {
			library.close();
		}
	}

	private File resource(String path) throws Exception {
		return new File(Objects.requireNonNull(getClass().getResource(path)).toURI());
	}
}
