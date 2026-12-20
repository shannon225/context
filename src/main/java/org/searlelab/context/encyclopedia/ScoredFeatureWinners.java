package org.searlelab.context.encyclopedia;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.concurrent.BlockingQueue;

import org.searlelab.msrawjava.io.StripeFileInterface;

import edu.washington.gs.maccoss.encyclopedia.algorithms.AbstractScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.ScoredPSM;
import edu.washington.gs.maccoss.encyclopedia.algorithms.TDCPeptideScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.percolator.PercolatorPeptide;
import edu.washington.gs.maccoss.encyclopedia.utils.Logger;

/** Reconciles scored observations from one acquisition in task submission order. */
final class ScoredFeatureWinners {
	private record Observation(int fraction, int scan, String modifiedSequence, byte charge, boolean decoy) {}
	private record Winner(ScoredPSM match, boolean tied) {}

	private final LinkedHashMap<Observation, Winner> winners = new LinkedHashMap<>();
	private final StripeFileInterface run;
	private final int xcorrIndex;
	private final int gaussianIndex;

	ScoredFeatureWinners(StripeFileInterface run, String[] scoreNames) {
		this.run = run;
		this.xcorrIndex = scoreIndex(scoreNames, "xCorrLib");
		this.gaussianIndex = scoreIndex(scoreNames, "correlationToGaussian");
	}

	void accept(AbstractScoringResult result) throws IOException {
		for (ScoredPSM candidate : result.getGoodMSMSCandidates()) {
			var scan = candidate.getMSMS();
			var entry = candidate.getLibraryEntry();
			var observation = new Observation(scan.getFraction(), scan.getSpectrumIndex(), entry.getPeptideModSeq(),
					entry.getPrecursorCharge(), entry.isDecoy());
			Winner previous = winners.get(observation);
			if (previous == null) {
				winners.put(observation, new Winner(candidate, false));
				continue;
			}
			if (scan.getScanStartTime() != previous.match().getMSMS().getScanStartTime()) {
				throw new IOException("Conflicting retention times for scored observation " + observation);
			}
			int order = compare(candidate, previous.match());
			if (order > 0) {
				winners.put(observation, new Winner(candidate, false));
			} else if (order == 0 && !previous.tied()
					&& !Arrays.equals(candidate.getAuxScores(), previous.match().getAuxScores())) {
				winners.put(observation, new Winner(previous.match(), true));
			}
		}
	}

	void emit(BlockingQueue<AbstractScoringResult> output) throws IOException {
		var ids = new HashSet<String>();
		int tied = 0;
		for (Winner winner : winners.values()) {
			ScoredPSM match = winner.match();
			String id = PercolatorPeptide.getPSMID(match.getLibraryEntry(), match.getMSMS().getScanStartTime(), run);
			if (!ids.add(id)) throw new IOException("Distinct scored observations share a feature id: " + id);
			if (winner.tied()) tied++;
		}
		for (Winner winner : winners.values()) {
			ScoredPSM match = winner.match();
			TDCPeptideScoringResult result = new TDCPeptideScoringResult();
			result.addStripe(match.getLibraryEntry(), match.getPrimaryScore(), match.getAuxScores(),
					match.getDeltaPrecursorMass(), match.getDeltaFragmentMass(), match.getMSMS());
			output.add(result);
		}
		Logger.logLine("Selected " + winners.size() + " scored observations. "
				+ tied + " had different feature values tied on all selection scores; kept the first submitted.");
	}

	private int compare(ScoredPSM candidate, ScoredPSM previous) {
		int primary = compareScore(candidate.getPrimaryScore(), previous.getPrimaryScore());
		if (primary != 0) return primary;
		float[] a = candidate.getAuxScores();
		float[] b = previous.getAuxScores();
		int xcorr = compareScore(a[xcorrIndex], b[xcorrIndex]);
		if (xcorr != 0) return xcorr;
		return compareScore(a[gaussianIndex], b[gaussianIndex]);
	}

	private static int compareScore(float left, float right) {
		float a = Float.isFinite(left) ? left : Float.NEGATIVE_INFINITY;
		float b = Float.isFinite(right) ? right : Float.NEGATIVE_INFINITY;
		return a > b ? 1 : a < b ? -1 : 0;
	}

	private static int scoreIndex(String[] scoreNames, String name) {
		int index = Arrays.asList(scoreNames).indexOf(name);
		if (index < 0) throw new IllegalArgumentException("Scorer did not provide " + name);
		return index;
	}
}
