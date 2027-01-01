package org.searlelab.context.xic;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.searlelab.context.encyclopedia.PeakEvidenceResult;
import org.searlelab.context.encyclopedia.PeakEvidenceWriter;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;
import org.searlelab.context.encyclopedia.EncyclopediaTwoPointOneScoringTask;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;
import org.searlelab.context.xic.StudyAssayPolicy.AdmissionRule;
import edu.washington.gs.maccoss.encyclopedia.algorithms.*;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import edu.washington.gs.maccoss.encyclopedia.datastructures.PrecursorScanMap;
import edu.washington.gs.maccoss.encyclopedia.datastructures.SearchParameters;
import edu.washington.gs.maccoss.encyclopedia.utils.Nothing;

/** Search, score only missing candidates, then emit one existing TDC result for the candidate set. */
public final class AssayScoringTask extends AbstractLibraryScoringTask {
	private final AssayCandidateTracker tracker;
	private final AssayCandidateTracker.Row row;
	private final Range isolationRange;
	private final float dutyCycle;
	private final Consumer<List<ScoredPSM>> diagnostics;
	private final StudyAssayPolicy policy;
	private final PeakEvidenceWriter audit;

    public AssayScoringTask(PSMScorer scorer, ArrayList<LibraryEntry> entries, ArrayList<FragmentScan> stripes,
            Range isolationRange, float dutyCycle, PrecursorScanMap precursors,
            BlockingQueue<AbstractScoringResult> queue, SearchParameters parameters,
            AssayCandidateTracker tracker, AssayCandidateTracker.Row row, Consumer<List<ScoredPSM>> diagnostics) {
        this(scorer, entries, stripes, isolationRange, dutyCycle, precursors, queue, parameters,
                tracker, row, diagnostics, StudyAssayPolicy.DEFAULT);
    }

	public AssayScoringTask(PSMScorer scorer, ArrayList<LibraryEntry> entries, ArrayList<FragmentScan> stripes,
			Range isolationRange, float dutyCycle, PrecursorScanMap precursors,
			BlockingQueue<AbstractScoringResult> queue, SearchParameters parameters,
			AssayCandidateTracker tracker, AssayCandidateTracker.Row row, Consumer<List<ScoredPSM>> diagnostics, StudyAssayPolicy policy) {
		this(scorer, entries, stripes, isolationRange, dutyCycle, precursors, queue, parameters,
				tracker, row, diagnostics, policy, null);
	}

	public AssayScoringTask(PSMScorer scorer, ArrayList<LibraryEntry> entries, ArrayList<FragmentScan> stripes,
			Range isolationRange, float dutyCycle, PrecursorScanMap precursors,
			BlockingQueue<AbstractScoringResult> queue, SearchParameters parameters,
			AssayCandidateTracker tracker, AssayCandidateTracker.Row row, Consumer<List<ScoredPSM>> diagnostics, StudyAssayPolicy policy,
			PeakEvidenceWriter audit) {
		super(scorer, entries, stripes, precursors, queue, parameters);
		policy.requirePair(entries);
		this.audit = audit;
		this.tracker = tracker; this.row = row; this.isolationRange = isolationRange;
		this.dutyCycle = dutyCycle; this.diagnostics = diagnostics; this.policy = policy;
	}

	@Override protected Nothing process() {
		if (policy.admissionRule == AdmissionRule.RAW_POSITIVE_FRAGMENTS && stripes.isEmpty()) return Nothing.NOTHING;
		var candidates = new ArrayList<ScoredPSM>();
		var observedPeaks = new java.util.IdentityHashMap<ScoredPSM, PeakEvidenceResult.Peak>();
		score(entries, false, candidates, observedPeaks);
		var scored = new HashSet<AssayCandidateTracker.CandidateKey>();
		for (ScoredPSM candidate : candidates) scored.add(AssayCandidateTracker.CandidateKey.of(candidate.getLibraryEntry()));
		var missing = new ArrayList<LibraryEntry>();
		for (LibraryEntry entry : entries) if (!scored.contains(AssayCandidateTracker.CandidateKey.of(entry))) missing.add(entry);
		if (policy.allowForcedExtraction && !missing.isEmpty()) score(missing, true, candidates, observedPeaks);
		// Intermediate task queues are private. Only the combined candidate set enters the output queue.
		var peaks = PeakEvidenceResult.enabled() ? new PeakEvidenceResult(row.number()) : null;
		TDCPeptideScoringResult result = peaks==null ? new TDCPeptideScoringResult() : peaks;
		for (ScoredPSM candidate : candidates) {
			result.addStripe(candidate.getLibraryEntry(), candidate.getPrimaryScore(),
				candidate.getAuxScores(), candidate.getDeltaPrecursorMass(), candidate.getDeltaFragmentMass(), candidate.getMSMS());
			if (peaks!=null) peaks.attach(observedPeaks.remove(candidate));
		}
		if (diagnostics != null) diagnostics.accept(result.getGoodMSMSCandidates());
		result.trim(1);
		tracker.retained(row, result.getGoodMSMSCandidates());
		resultsQueue.add(result);
		return Nothing.NOTHING;
	}

	private void score(ArrayList<LibraryEntry> selected, boolean forcedPass, ArrayList<ScoredPSM> candidates,
			java.util.IdentityHashMap<ScoredPSM, PeakEvidenceResult.Peak> observedPeaks) {
		var queue = new LinkedBlockingQueue<AbstractScoringResult>();
		int first = candidates.size();
		new EncyclopediaTwoPointOneScoringTask(scorer, selected, stripes, isolationRange, dutyCycle, precursors,
				queue, parameters, observed -> {
					tracker.scored(row, observed, forcedPass);
					candidates.addAll(observed);
				}, policy.bounds(row.window()), forcedPass, policy, row, audit).call();
		var completed = queue.poll();
		if (policy.admissionRule == AdmissionRule.RAW_POSITIVE_FRAGMENTS && completed == null)
			throw new IllegalStateException("Incomplete study scoring for assay row " + row.number());
		if (completed instanceof PeakEvidenceResult source) {
			for (var candidate : candidates.subList(first, candidates.size()))
				observedPeaks.put(candidate, source.require(candidate));
		}
	}
}
