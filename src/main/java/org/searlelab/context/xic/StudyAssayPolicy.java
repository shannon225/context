package org.searlelab.context.xic;

import java.util.ArrayList;
import java.util.List;
import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.msrawjava.model.FragmentScan;
import org.searlelab.msrawjava.model.Range;

/** Isolated Phase 2 experimental configuration; never used by production builds. */
public enum StudyAssayPolicy {
    RT1(false, false), RT2(true, false), RT3(true, true);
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
