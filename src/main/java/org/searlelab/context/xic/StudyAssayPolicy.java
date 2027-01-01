package org.searlelab.context.xic;

import java.util.ArrayList;
import java.util.List;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;

/** Isolated Phase 2 experimental configuration; never used by production builds. */
public enum StudyAssayPolicy {
    // Stable study IDs for archived commands, scan logs and cache keys. PC1 reuses RT1.
    SCHEDULED_WITHOUT_FORCED_EXTRACTION("RT1", SearchScope.SCHEDULED, AdmissionRule.CORRELATED_FRAGMENTS, false),
    SCHEDULED_WITH_FORCED_EXTRACTION("RT2", SearchScope.SCHEDULED, AdmissionRule.CORRELATED_FRAGMENTS, true),
    FULL_GRADIENT_WITH_FORCED_EXTRACTION("RT3", SearchScope.FULL_GRADIENT, AdmissionRule.CORRELATED_FRAGMENTS, true),
    PC2("PC2", SearchScope.SCHEDULED, AdmissionRule.RAW_POSITIVE_FRAGMENTS, false),
    PC3("PC3", SearchScope.SCHEDULED, AdmissionRule.RAW_POSITIVE_FRAGMENTS, true);

    public enum SearchScope { SCHEDULED, FULL_GRADIENT }
    public enum AdmissionRule { CORRELATED_FRAGMENTS, RAW_POSITIVE_FRAGMENTS }

    public static final StudyAssayPolicy DEFAULT = SCHEDULED_WITH_FORCED_EXTRACTION;
    private final String studyId;
    public final SearchScope searchScope;
    public final AdmissionRule admissionRule;
    public final boolean allowForcedExtraction;

    StudyAssayPolicy(String studyId, SearchScope searchScope, AdmissionRule admissionRule, boolean allowForcedExtraction) {
        this.studyId = studyId;
        this.searchScope = searchScope;
        this.admissionRule = admissionRule;
        this.allowForcedExtraction = allowForcedExtraction;
    }

    public void requirePair(List<LibraryEntry> entries) {
        // Validate the original assignment before the assay splits off any one-sided fallback.
        if (admissionRule == AdmissionRule.RAW_POSITIVE_FRAGMENTS
                && (entries.size()!=2 || entries.get(0).isDecoy() || !entries.get(1).isDecoy()
                || entries.get(0).getPrecursorCharge()!=entries.get(1).getPrecursorCharge()
                || entries.get(0).getPeptideModSeq().equals(entries.get(1).getPeptideModSeq()))) {
            throw new IllegalStateException("Expected a distinct assigned study search decoy for "
                    + (entries.isEmpty() ? "empty search" : entries.get(0).getPeptideModSeq()));
        }
    }

    @Override public String toString() {
        return studyId;
    }

    public static StudyAssayPolicy resolve(String studyId) {
        for (StudyAssayPolicy policy : values()) {
            if (policy.studyId.equals(studyId)) return policy;
        }
        throw new IllegalArgumentException("Unknown study assay arm: " + studyId);
    }

    public static StudyAssayPolicy current() {
        return resolve(System.getProperty("context.study.assay.arm", DEFAULT.studyId));
    }

    public Range extractionBounds(IsolationWindow window) {
        // Bootstrap scoring uses no additional scans around the eligible peak centers.
        return peakSelectionBounds(window);
    }

    public Range peakSelectionBounds(IsolationWindow window) {
        return searchScope == SearchScope.FULL_GRADIENT ? new Range(-Float.MAX_VALUE, Float.MAX_VALUE)
                : new Range(window.getRtMin(), window.getRtMax());
    }
    public ArrayList<FragmentScan> select(List<FragmentScan> scans, IsolationWindow window) {
        var selected = new ArrayList<FragmentScan>();
        Range bounds = extractionBounds(window);
        for (FragmentScan scan : scans)
            if (bounds.contains(scan.getScanStartTime())) selected.add(scan);
        return selected;
    }
}
