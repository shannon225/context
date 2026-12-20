package org.searlelab.context.encyclopedia;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.LinkedBlockingQueue;

import org.junit.Test;
import org.searlelab.msrawjava.io.encyclopedia.EncyclopeDIAFile;
import org.searlelab.msrawjava.model.FragmentScan;

import edu.washington.gs.maccoss.encyclopedia.algorithms.AbstractScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.ScoredPSM;
import edu.washington.gs.maccoss.encyclopedia.algorithms.TDCPeptideScoringResult;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;

public class ScoredFeatureWinnersTest {
	private static final String[] SCORES = {"primary", "correlationToGaussian", "evalue", "xCorrLib"};

	@Test
	public void usesApprovedScoreOrderAndKeepsFirstFullTie() throws Exception {
		var target = entry("PEPTIDEK", 2);
		var scan = scan(0, 42, 100f);
		var reader = reader();
		try {
			var winners = new ScoredFeatureWinners(reader, SCORES);
			winners.accept(result(target, scan, 1f, .9f, .9f, 1f));
			winners.accept(result(target, scan, 2f, .1f, .1f, 2f)); // Primary wins.
			winners.accept(result(target, scan, 2f, .2f, .0f, 3f)); // Library XCorr wins.
			winners.accept(result(target, scan, 2f, .2f, .3f, 4f)); // Gaussian correlation wins.
			winners.accept(result(target, scan, 2f, .2f, .3f, 5f)); // Different E-value, still a full tie.
			winners.accept(result(target, scan, 2f, .2f, .3f, 4f)); // Exact copy.
			List<ScoredPSM> selected = emit(winners);
			assertEquals(1, selected.size());
			assertEquals(4f, selected.get(0).getAuxScores()[2], 0f);
		} finally {
			reader.close();
		}
	}

	@Test
	public void preservesDifferentScansFractionsSequencesChargesAndLabels() throws Exception {
		var target = entry("PEPTIDEK", 2);
		var constants = SearchParameterParser.getDefaultParametersObject().getAAConstants();
		var decoy = new LibraryEntry("synthetic", new HashSet<>(), target.getPrecursorMZ(),
				(byte) 2, target.getPeptideModSeq(), 1, 0f, 1f, new double[] {250},
				new float[] {10}, Optional.empty(), constants) {
			@Override public boolean isDecoy() { return true; }
		};
		var reader = reader();
		try {
			var winners = new ScoredFeatureWinners(reader, SCORES);
			winners.accept(result(target, scan(0, 42, 100f), 1f, .1f, .1f, 0f));
			winners.accept(result(target, scan(0, 43, 101f), 1f, .1f, .1f, 0f));
			winners.accept(result(target, scan(1, 42, 102f), 1f, .1f, .1f, 0f));
			winners.accept(result(entry("PEPTIDDK", 2), scan(0, 42, 100f), 1f, .1f, .1f, 0f));
			winners.accept(result(entry("PEPTIDEK", 3), scan(0, 42, 100f), 1f, .1f, .1f, 0f));
			winners.accept(result(decoy, scan(0, 42, 100f), 1f, .1f, .1f, 0f));
			assertEquals(6, emit(winners).size());
		} finally {
			reader.close();
		}
	}

	@Test
	public void rejectsConflictingTimesForOneObservation() throws Exception {
		var reader = reader();
		try {
			var target = entry("PEPTIDEK", 2);
			var winners = new ScoredFeatureWinners(reader, SCORES);
			winners.accept(result(target, scan(0, 42, 100f), 1f, .1f, .1f, 0f));
			assertThrows(IOException.class,
					() -> winners.accept(result(target, scan(0, 42, 101f), 1f, .1f, .1f, 0f)));
		} finally {
			reader.close();
		}
	}

	private static EncyclopeDIAFile reader() throws IOException {
		return new EncyclopeDIAFile() {
			@Override public String getOriginalFileName() { return "run.dia"; }
		};
	}

	private static List<ScoredPSM> emit(ScoredFeatureWinners winners) throws IOException {
		var queue = new LinkedBlockingQueue<AbstractScoringResult>();
		winners.emit(queue);
		return queue.stream().flatMap(result -> result.getGoodMSMSCandidates().stream()).toList();
	}

	private static LibraryEntry entry(String sequence, int charge) {
		var constants = SearchParameterParser.getDefaultParametersObject().getAAConstants();
		return new LibraryEntry("synthetic", new HashSet<>(), constants.getChargedMass(sequence, (byte) charge),
				(byte) charge, sequence, 1, 0f, 1f, new double[] {250}, new float[] {10}, Optional.empty(), constants);
	}

	private static FragmentScan scan(int fraction, int index, float time) {
		return new FragmentScan("run.dia", "scan=" + index, index, 500d, time, fraction,
				null, 400d, 600d, new double[] {250}, new float[] {10}, new float[] {1},
				(byte) 2, 400d, 600d);
	}

	private static TDCPeptideScoringResult result(LibraryEntry entry, FragmentScan scan,
			float primary, float xcorr, float gaussian, float evalue) {
		var result = new TDCPeptideScoringResult();
		result.addStripe(entry, primary, new float[] {primary, gaussian, evalue, xcorr}, 0f, 0f, scan);
		return result;
	}
}
