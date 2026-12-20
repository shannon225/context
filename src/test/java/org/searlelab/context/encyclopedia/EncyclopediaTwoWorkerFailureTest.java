package org.searlelab.context.encyclopedia;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
import edu.washington.gs.maccoss.encyclopedia.datastructures.PrecursorScanMap;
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
	public void pairedSearchKeepsFirstSubmittedWhenSecondWorkerPublishesFirst() throws Exception {
		var settings = SearchParameterParser.getDefaultParameters();
		settings.put("-numberOfThreadsUsed", "2");
		var parameters = SearchParameterParser.parseParameters(settings);
		var secondPublished = new CountDownLatch(1);
		var submitted = new AtomicInteger();
		var fixture = new ArrayList<LibraryEntry>();
		var fixtureScans = new ArrayList<FragmentScan>();
		var factory = new ContextEncyclopediaScoringFactory(parameters) {
			@Override public AbstractLibraryScoringTask getScoringTask(PSMScorer scorer,
					ArrayList<LibraryEntry> entries, ArrayList<FragmentScan> stripes, Range range,
					float duty, PrecursorScanMap precursors, BlockingQueue<AbstractScoringResult> queue) {
				int order = submitted.getAndIncrement();
				if (order == 0) {
					fixture.add(entries.get(0));
					fixtureScans.add(stripes.get(0));
				}
				return new AbstractLibraryScoringTask(scorer, entries, stripes, precursors, queue, parameters) {
					@Override protected Nothing process() {
						if (order > 1) return Nothing.NOTHING;
						if (order == 0) {
							try {
								assertTrue("Second task must publish first", secondPublished.await(5, TimeUnit.SECONDS));
							} catch (InterruptedException interrupted) {
								Thread.currentThread().interrupt();
								throw new AssertionError(interrupted);
							}
						}
						var result = new TDCPeptideScoringResult();
						var names = Arrays.asList(scorer.getAuxScoreNames(null));
						float[] scores = new float[names.size()];
						scores[names.indexOf("primary")] = 1f;
						scores[names.indexOf("evalue")] = order == 0 ? 2f : 3f;
						result.addStripe(fixture.get(0), 1f, scores, 0f, 0f, fixtureScans.get(0));
						queue.add(result);
						if (order == 1) secondPublished.countDown();
						return Nothing.NOTHING;
					}
				};
			}
		};
		File features = search("submission-order", factory, true);
		var rows = Files.readAllLines(features.toPath());
		assertEquals(2, rows.size());
		int evalue = Arrays.asList(rows.get(0).split("\t")).indexOf("evalue");
		assertEquals(2f, Float.parseFloat(rows.get(1).split("\t")[evalue]), 0f);
	}

	private File search(String name, ContextEncyclopediaScoringFactory factory) throws Exception {
		return search(name, factory, false);
	}

	private File search(String name, ContextEncyclopediaScoringFactory factory, boolean paired) throws Exception {
		LibraryFile library = new LibraryFile();
		try {
			library.openFile(resource("/org/searlelab/context/io/IL2_and_IL15_Combo.elib"));
			File raw = resource("/org/searlelab/context/io/IL2A_GPFDIA_0combined_masked0_assay.dia");
			File fasta = resource("/org/searlelab/context/mprophet/mus_musculus_reviewed_uniprot.fasta");
			var job = new EncyclopediaTwoJobData(raw, fasta, library, library,
					new File(temporaryFolder.newFolder(name), "search"), factory);
			var reader = job.getDiaFileReader();
			try {
				if (paired) {
					EncyclopediaTwo.generatePairedFeatureFile(new EmptyProgressIndicator(false), library, job, reader,
							new SearchPairSidecar());
				} else {
					EncyclopediaTwo.generateFeatureFile(new EmptyProgressIndicator(false), library, job, reader,
							Optional.empty(), OptionalInt.empty());
				}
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
