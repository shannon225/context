package org.searlelab.context.xic;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.ArrayList;
import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.msrawjava.model.FragmentScan;
public class StudyAssayPolicyTest {
    @Test public void closedBoundsAndNativeAllScans() {
        var window = new IsolationWindow("PEPTIDEK", 500, (byte) 2, 100, 102, false);
        var scans = new ArrayList<FragmentScan>();
        for (int time : new int[]{99,100,101,102,103}) scans.add(new FragmentScan("synthetic", "scan"+time,
            time,500,time,1,null,499,501,new double[]{100},new float[]{1},new float[]{0},(byte)2,100,2000));
        for (var arm : new StudyAssayPolicy[]{StudyAssayPolicy.RT1,StudyAssayPolicy.RT2,
                StudyAssayPolicy.PC2,StudyAssayPolicy.PC3}) {
            assertEquals(3,arm.select(scans,window).size());
            assertEquals(100,arm.select(scans,window).get(0).getScanStartTime(),0);
            assertEquals(102,arm.select(scans,window).get(2).getScanStartTime(),0);
        }
        assertEquals(scans,StudyAssayPolicy.RT3.select(scans,window));
        assertEquals(5,scans.size());
        assertFalse(StudyAssayPolicy.PC2.force);
        assertTrue(StudyAssayPolicy.PC3.force);
        assertFalse(StudyAssayPolicy.RT1.force);
        assertTrue(StudyAssayPolicy.RT2.force);
        assertTrue(StudyAssayPolicy.RT3.force);
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsUnknownArm() {
        StudyAssayPolicy.resolve("invalid");
    }
}
