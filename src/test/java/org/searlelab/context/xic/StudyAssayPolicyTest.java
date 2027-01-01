package org.searlelab.context.xic;
import org.junit.Test;
import org.searlelab.context.xic.StudyAssayPolicy.AdmissionRule;
import org.searlelab.context.xic.StudyAssayPolicy.SearchScope;
import static org.junit.Assert.*;
import java.util.ArrayList;
import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.msrawjava.model.FragmentScan;
public class StudyAssayPolicyTest {
    @Test public void studyIdsPreserveScoringSettings() {
        assertPolicy("RT1", SearchScope.SCHEDULED, AdmissionRule.CORRELATED_FRAGMENTS, false);
        assertPolicy("RT2", SearchScope.SCHEDULED, AdmissionRule.CORRELATED_FRAGMENTS, true);
        assertPolicy("RT3", SearchScope.FULL_GRADIENT, AdmissionRule.CORRELATED_FRAGMENTS, true);
        assertPolicy("PC2", SearchScope.SCHEDULED, AdmissionRule.RAW_POSITIVE_FRAGMENTS, false);
        assertPolicy("PC3", SearchScope.SCHEDULED, AdmissionRule.RAW_POSITIVE_FRAGMENTS, true);
    }

    private static void assertPolicy(String id, SearchScope scope, AdmissionRule rule, boolean allowForcedExtraction) {
        var policy = StudyAssayPolicy.resolve(id);
        assertEquals(id, policy.toString());
        assertEquals(id, scope, policy.searchScope);
        assertEquals(id, rule, policy.admissionRule);
        assertEquals(id, allowForcedExtraction, policy.allowForcedExtraction);
    }

    @Test public void archivedArmIdsSelectTheNamedPolicies() {
        assertSame(StudyAssayPolicy.SCHEDULED_WITHOUT_FORCED_EXTRACTION, StudyAssayPolicy.resolve("RT1"));
        assertSame(StudyAssayPolicy.SCHEDULED_WITH_FORCED_EXTRACTION, StudyAssayPolicy.resolve("RT2"));
        assertSame(StudyAssayPolicy.FULL_GRADIENT_WITH_FORCED_EXTRACTION, StudyAssayPolicy.resolve("RT3"));
    }

    @Test public void unsetStudyArmPreservesFullGradientDefault() {
        String key = "context.study.assay.arm";
        String old = System.clearProperty(key);
        try {
            assertSame(StudyAssayPolicy.FULL_GRADIENT_WITH_FORCED_EXTRACTION, StudyAssayPolicy.current());
        } finally {
            if (old != null) System.setProperty(key, old);
        }
    }

    @Test public void scheduledBoundsAreClosedAndFullGradientKeepsAllScans() {
        var window = new IsolationWindow("PEPTIDEK", 500, (byte) 2, 100, 102, false);
        var scans = new ArrayList<FragmentScan>();
        for (int time : new int[]{99,100,101,102,103}) scans.add(new FragmentScan("synthetic", "scan"+time,
            time,500,time,1,null,499,501,new double[]{100},new float[]{1},new float[]{0},(byte)2,100,2000));
        for (var arm : new StudyAssayPolicy[]{
                StudyAssayPolicy.SCHEDULED_WITHOUT_FORCED_EXTRACTION,
                StudyAssayPolicy.SCHEDULED_WITH_FORCED_EXTRACTION,
                StudyAssayPolicy.PC2,StudyAssayPolicy.PC3}) {
            assertEquals(3,arm.select(scans,window).size());
            assertEquals(100,arm.select(scans,window).get(0).getScanStartTime(),0);
            assertEquals(102,arm.select(scans,window).get(2).getScanStartTime(),0);
        }
        assertEquals(scans,StudyAssayPolicy.FULL_GRADIENT_WITH_FORCED_EXTRACTION.select(scans,window));
        assertEquals(5,scans.size());
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsUnknownArm() {
        StudyAssayPolicy.resolve("invalid");
    }
}
