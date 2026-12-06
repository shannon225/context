package org.searlelab.context.encyclopedia;

import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.TreeSet;
import java.util.concurrent.BlockingQueue;

import org.searlelab.msrawjava.io.StripeFileInterface;
import org.searlelab.msrawjava.model.FragmentScan;

import edu.washington.gs.maccoss.encyclopedia.algorithms.AbstractScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.ScoredPSM;
import edu.washington.gs.maccoss.encyclopedia.algorithms.TDCPeptideScoringResult;
import edu.washington.gs.maccoss.encyclopedia.algorithms.percolator.PercolatorPeptide;
import edu.washington.gs.maccoss.encyclopedia.datastructures.AminoAcidConstants;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import edu.washington.gs.maccoss.encyclopedia.utils.massspec.PeptideUtils;

/** Reconciles competition winners that refer to the same observation across source entries and stripes. */
final class ScoredFeatureWinners {
	private record FeatureKey(String sequence, byte charge, int fraction, int scan, boolean decoy) {}
	private record Winner(ScoredPSM match, SearchPairSidecar.Relation relation) {}

	private final HashMap<FeatureKey, Winner> winners = new HashMap<>();
	private final StripeFileInterface run;
	private final AminoAcidConstants constants;

	ScoredFeatureWinners(StripeFileInterface run, AminoAcidConstants constants) {
		this.run = run;
		this.constants = constants;
	}

	void accept(AbstractScoringResult result, EncyclopediaTwo.SearchSelection selection) throws IOException {
		for (ScoredPSM match : result.getGoodMSMSCandidates()) {
			FragmentScan scan = match.getMSMS();
			if (scan == null) continue;
			LibraryEntry entry = match.getLibraryEntry();
			FeatureKey key = new FeatureKey(PeptideUtils.getCorrectedMasses(entry.getPeptideModSeq(), constants),
					entry.getPrecursorCharge(), scan.getFraction(), scan.getSpectrumIndex(), entry.isDecoy());
			accept(key, new Winner(match, SearchPairSidecar.relationFor(selection, entry)));
		}
	}

	private synchronized void accept(FeatureKey key, Winner candidate) throws IOException {
		Winner existing = winners.get(key);
		if (existing != null && !existing.relation().equals(candidate.relation())) {
			throw new IOException("Conflicting search-pair relations for " + key + ": "
					+ existing.relation() + " versus " + candidate.relation());
		}
		if (existing == null || compare(candidate.match(), existing.match()) > 0) winners.put(key, candidate);
	}

	private static int compare(ScoredPSM left, ScoredPSM right) {
		int order = left.compareTo(right);
		if (order != 0) return order;
		// Prefer a stable source when the scorer ties, then compare fields that can distinguish output rows.
		LibraryEntry a = left.getLibraryEntry();
		LibraryEntry b = right.getLibraryEntry();
		order = Comparator.nullsFirst(String::compareTo).compare(a.getSource(), b.getSource());
		if (order == 0) order = new TreeSet<>(a.getAccessions()).toString().compareTo(new TreeSet<>(b.getAccessions()).toString());
		if (order == 0) order = Double.compare(a.getPrecursorMZ(), b.getPrecursorMZ());
		if (order == 0) order = Arrays.compare(left.getAuxScores(), right.getAuxScores());
		if (order == 0) order = Float.compare(left.getDeltaPrecursorMass(), right.getDeltaPrecursorMass());
		if (order == 0) order = Float.compare(left.getDeltaFragmentMass(), right.getDeltaFragmentMass());
		return order;
	}

	void emit(BlockingQueue<AbstractScoringResult> output, SearchPairSidecar pairs) throws IOException {
		// The existing feature ID uses RT. Detect collisions between distinct scans before writing any rows.
		HashSet<String> ids = new HashSet<>();
		for (Winner winner : winners.values()) {
			String id = featureId(winner.match());
			if (!ids.add(id)) throw new IOException("Distinct scans share the same feature id: " + id);
		}
		for (Winner winner : winners.values()) {
			ScoredPSM match = winner.match();
			TDCPeptideScoringResult result = new TDCPeptideScoringResult();
			result.addStripe(match.getLibraryEntry(), match.getPrimaryScore(), match.getAuxScores(),
					match.getDeltaPrecursorMass(), match.getDeltaFragmentMass(), match.getMSMS());
			if (pairs != null) pairs.recordWinner(featureId(match), winner.relation());
			output.add(result);
		}
		winners.clear();
	}

	private String featureId(ScoredPSM match) {
		return PercolatorPeptide.getPSMID(match.getLibraryEntry(), match.getMSMS().getScanStartTime(), run);
	}
}
