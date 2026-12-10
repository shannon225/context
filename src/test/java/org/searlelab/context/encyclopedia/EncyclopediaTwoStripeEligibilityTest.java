package org.searlelab.context.encyclopedia;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.BlockingQueue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.searlelab.msrawjava.io.encyclopedia.EncyclopeDIAFile;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;
import org.searlelab.msrawjava.model.WindowData;

import edu.washington.gs.maccoss.encyclopedia.algorithms.AbstractLibraryScoringTask;
import edu.washington.gs.maccoss.encyclopedia.algorithms.AbstractScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.PSMScorer;
import edu.washington.gs.maccoss.encyclopedia.algorithms.library.EncyclopediaTwoJobData;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import edu.washington.gs.maccoss.encyclopedia.datastructures.PrecursorScanMap;
import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryFile;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;
import edu.washington.gs.maccoss.encyclopedia.utils.Nothing;
import edu.washington.gs.maccoss.encyclopedia.utils.threading.EmptyProgressIndicator;

public class EncyclopediaTwoStripeEligibilityTest {
	@Rule public TemporaryFolder temporary = new TemporaryFolder();
	// These two nonoverlapping windows each contain distinct entries from the checked-in IL2/IL15 library.
	private static final Range FIRST = new Range(450.240, 450.244);
	private static final Range SECOND = new Range(450.245, 450.249);

	@Test
	public void advancesAfterShortStripe() throws Exception {
		assertOnlySecondStripeScored(score(9, 1));
	}

	@Test
	public void advancesAfterNonpositiveDutyCycle() throws Exception {
		// SQLite stores NaN as NULL and the ranges table requires a value.
		assertFalse(EncyclopediaTwo.validDutyCycle(Float.NaN));
		for (float duty : new float[]{0, -1, Float.POSITIVE_INFINITY}) {
			assertFalse(EncyclopediaTwo.validDutyCycle(duty));
			assertOnlySecondStripeScored(score(10, duty));
		}
	}

	@Test
	public void comparesSixAndTenOnIdenticalMasks() throws Exception {
		for (int firstCount : List.of(5, 6, 9, 10)) {
			File mask = writeMask(firstCount, 1);
			for (int threshold : List.of(6, 10)) {
				List<Submission> observed = score(mask, threshold);
				assertEquals(firstCount >= threshold, observed.stream().anyMatch(x -> x.range().equals(FIRST)));
				assertOnlySecondStripeScored(observed.stream().filter(x -> x.range().equals(SECOND)).toList());
			}
		}
		assertOnlySecondStripeScored(score(writeMask(10, 0), 6));
	}

	private record Submission(Range range, List<Integer> scanIds, double entryMz) {
	}

	private static void assertOnlySecondStripeScored(List<Submission> observed) {
		assertFalse("The valid second stripe never reached scoring", observed.isEmpty());
		for (Submission submission : observed) {
			assertEquals(SECOND, submission.range());
			assertEquals(10, submission.scanIds().size());
			assertTrue(submission.scanIds().stream().allMatch(id -> id >= 100 && id < 110));
			assertTrue(SECOND.contains(submission.entryMz()));
		}
	}

	private List<Submission> score(int firstCount, float firstDuty) throws Exception {
		return score(writeMask(firstCount, firstDuty), EncyclopediaTwo.MINIMUM_STRIPE_SCANS);
	}

	private File writeMask(int firstCount, float firstDuty) throws Exception {
		File raw = new File(temporary.newFolder(), "stripes.dia");
		var dia = new EncyclopeDIAFile();
		try {
			dia.openFile();
			dia.setRanges(new HashMap<>(Map.of(FIRST, new WindowData(firstDuty, firstCount), SECOND, new WindowData(1, 10))));
			dia.addStripe(scans(FIRST, 1, firstCount));
			dia.addStripe(scans(SECOND, 100, 10));
			dia.saveAsFile(raw);
		} finally {
			dia.close();
		}
		return raw;
	}

	private List<Submission> score(File raw, int minimumScans) throws Exception {
		List<Submission> observed = new ArrayList<>();
		var parameters = SearchParameterParser.getDefaultParametersObject();
		var factory = new ContextEncyclopediaScoringFactory(parameters) {
			@Override public AbstractLibraryScoringTask getScoringTask(PSMScorer scorer,
					ArrayList<LibraryEntry> entries, ArrayList<FragmentScan> scans, Range range,
					float duty, PrecursorScanMap precursors, BlockingQueue<AbstractScoringResult> queue) {
				observed.add(new Submission(range, scans.stream().map(FragmentScan::getSpectrumIndex).toList(),
						entries.get(0).getPrecursorMZ()));
				return new AbstractLibraryScoringTask(scorer, entries, scans, precursors, queue, parameters) {
					@Override protected Nothing process() { return Nothing.NOTHING; }
				};
			}
		};
		LibraryFile library = new LibraryFile();
		try {
			library.openFile(resource("/org/searlelab/context/io/IL2_and_IL15_Combo.elib"));
			var job = new EncyclopediaTwoJobData(raw, resource("/org/searlelab/context/mprophet/mus_musculus_reviewed_uniprot.fasta"),
					library, library, new File(raw.getParentFile(), "search"), factory);
			var reader = job.getDiaFileReader();
			try {
				EncyclopediaTwo.generateFeatureFile(new EmptyProgressIndicator(false), library, job, reader,
						Optional.empty(), OptionalInt.empty(), ignored -> {}, minimumScans);
			} finally {
				reader.close();
			}
		} finally {
			library.close();
		}
		return observed;
	}

	private static ArrayList<FragmentScan> scans(Range range, int firstId, int count) {
		ArrayList<FragmentScan> scans = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			int id = firstId + i;
			scans.add(new FragmentScan("scan=" + id, "precursor", id, range.getMiddle(), i + 1, 0, 5f,
					range.getStart(), range.getStop(), new double[] {110}, new float[] {1}, null, (byte) 2, 1, 1));
		}
		return scans;
	}

	private File resource(String name) throws Exception {
		return new File(getClass().getResource(name).toURI());
	}
}
