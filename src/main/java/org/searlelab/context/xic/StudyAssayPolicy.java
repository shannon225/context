package org.searlelab.context.xic;

import java.util.ArrayList;
import java.util.List;
import edu.washington.gs.maccoss.encyclopedia.datastructures.LibraryEntry;
import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;

/** Isolated Phase 2 experimental configuration; never used by production builds. */
public enum StudyAssayPolicy {
    RT1(false, false), RT2(true, false), RT3(true, true),
    PC2(false, false), PC3(true, false);

    public boolean nativeAdmission() {
        return this == PC2 || this == PC3;
    }
    public void requirePair(List<LibraryEntry> entries) {
        // Validate the original assignment before the assay splits off any one-sided fallback.
        if (nativeAdmission() && (entries.size()!=2 || entries.get(0).isDecoy() || !entries.get(1).isDecoy()
                || entries.get(0).getPrecursorCharge()!=entries.get(1).getPrecursorCharge()
                || entries.get(0).getPeptideModSeq().equals(entries.get(1).getPeptideModSeq()))) {
            throw new IllegalStateException("Expected a distinct assigned study search decoy for "
                    + (entries.isEmpty() ? "empty search" : entries.get(0).getPeptideModSeq()));
        }
    }

    public final boolean force, fullGradient;
    StudyAssayPolicy(boolean force, boolean fullGradient) {
        this.force = force;
        this.fullGradient = fullGradient;
    }
    public static StudyAssayPolicy resolve(String name) {
        return valueOf(name);
    }
    public static StudyAssayPolicy current() {
        return resolve(System.getProperty("context.study.assay.arm", "RT3"));
    }
    public Range bounds(IsolationWindow window) {
        return fullGradient ? new Range(-Float.MAX_VALUE, Float.MAX_VALUE)
                : new Range(window.getRtMin(), window.getRtMax());
    }
    public ArrayList<FragmentScan> select(List<FragmentScan> scans, IsolationWindow window) {
        var selected = new ArrayList<FragmentScan>();
        Range bounds = bounds(window);
        for (FragmentScan scan : scans)
            if (bounds.contains(scan.getScanStartTime())) selected.add(scan);
        return selected;
    }
}
