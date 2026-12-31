package org.searlelab.context.io;

import static org.junit.Assert.*;
import java.util.Map;
import org.junit.Test;
import edu.washington.gs.maccoss.encyclopedia.datastructures.SearchParameters;
import edu.washington.gs.maccoss.encyclopedia.datastructures.parameters.InstrumentSpecificSearchParameters;
import edu.washington.gs.maccoss.encyclopedia.utils.massspec.FragmentationType;

public class StudySearchParametersTest {
    private void assertSettings(String requested, InstrumentSpecificSearchParameters instrument, double expected,
            String units, Map<String,String> metadata, FragmentationType frag) {
        SearchParameters p = StudySearchParameters.resolve(requested, metadata);
        assertEquals(instrument, p.getInstrument());
        for (var tol : new edu.washington.gs.maccoss.encyclopedia.utils.massspec.MassTolerance[]{
            p.getPrecursorTolerance(), p.getFragmentTolerance(), p.getLibraryFragmentTolerance()}) {
            assertEquals(expected, tol.getToleranceThreshold(), 0.000001);
            assertTrue(tol.toString().endsWith(units));
        }
        assertEquals(frag, p.getFragType());
    }
    @Test public void astralIgnoresRecordedRefinements() {
        assertSettings("Orbitrap/Astral", InstrumentSpecificSearchParameters.OrbitrapAstral, 10, "PPM",
            Map.of("-instrument","Iontrap/Iontrap","-ptol","15.393614768981934","-ftol","5.3120265",
            "-lftol","0.4","-lftolunits","AMU","-adjustTolerances","true","-frag","CID"), FragmentationType.CID);
    }
    @Test public void ionTrapSetsAllThreeDaTolerancesDespiteMetadata() {
        assertSettings("Iontrap/Iontrap", InstrumentSpecificSearchParameters.IontrapIontrap, 0.4, "AMU",
            Map.of("-ptol","10","-ptolunits","PPM","-lftol","NaN","conversion.demux.massTolerance.ppm","10",
            "-frag","CID"), FragmentationType.CID);
    }
    @Test public void orbitrapDefaultsToHcdOnlyIfMissing() {
        assertSettings("Orbitrap/Orbitrap", InstrumentSpecificSearchParameters.OrbitrapOrbitrap, 10, "PPM",
            Map.of(), FragmentationType.HCD);
        assertSettings("Orbitrap/Orbitrap", InstrumentSpecificSearchParameters.OrbitrapOrbitrap, 10, "PPM",
            Map.of("-frag","ETD"), FragmentationType.ETD);
    }
    @Test(expected=IllegalArgumentException.class) public void unknownAnalyzerFails() {
        StudySearchParameters.resolve("unknown", Map.of("-instrument","Astral"));
    }
    @Test(expected=IllegalArgumentException.class) public void missingAnalyzerFails() {
        StudySearchParameters.resolve(null, Map.of("-instrument","Astral"));
    }
    @Test(expected=IllegalArgumentException.class) public void unknownFragmentationFails() {
        StudySearchParameters.resolve("Orbitrap/Astral", Map.of("-frag","unknown"));
    }
}
