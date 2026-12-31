package org.searlelab.context.io;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.TreeMap;
import edu.washington.gs.maccoss.encyclopedia.datastructures.SearchParameters;
import edu.washington.gs.maccoss.encyclopedia.datastructures.parameters.InstrumentSpecificSearchParameters;
import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryFile;
import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryInterface;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;
import edu.washington.gs.maccoss.encyclopedia.utils.Logger;
import edu.washington.gs.maccoss.encyclopedia.utils.massspec.FragmentationType;

/** Opt-in regression-study policy, not a proposed production CLI. */
final class StudySearchParameters {
    static final String ANALYZER_PROPERTY = "context.study.analyzer";
    private StudySearchParameters() {}

    static boolean enabled() { return System.getProperty(ANALYZER_PROPERTY) != null; }

    static SearchParameters resolve(String requested, Map<String,String> metadata) {
        if (requested == null) throw new IllegalArgumentException("Explicit study analyzer required");
        InstrumentSpecificSearchParameters preset = switch (requested) {
            case "Orbitrap/Astral" -> InstrumentSpecificSearchParameters.OrbitrapAstral;
            case "Orbitrap/Orbitrap" -> InstrumentSpecificSearchParameters.OrbitrapOrbitrap;
            case "Iontrap/Iontrap" -> InstrumentSpecificSearchParameters.IontrapIontrap;
            default -> throw new IllegalArgumentException("Unsupported study analyzer: " + requested);
        };
        var parameters = preset.overwriteParameters(SearchParameterParser.getDefaultParameters());
        parameters.put(SearchParameters.INSTRUMENT, preset.toString());
        boolean low = preset == InstrumentSpecificSearchParameters.IontrapIontrap;
        for (String field : new String[]{"-ptol", "-ftol", "-lftol"}) {
            parameters.put(field, low ? "0.4" : "10");
            parameters.put(field + "units", low ? "AMU" : "PPM");
        }
        String recorded = metadata.get("-frag");
        FragmentationType fragmentation = recorded == null || recorded.isBlank()
            ? FragmentationType.HCD : FragmentationType.getFragmentationType(recorded.strip());
        if (fragmentation == null) throw new IllegalArgumentException("Unrecognized library fragmentation: " + recorded);
        parameters.put("-frag", FragmentationType.toString(fragmentation));
        return SearchParameterParser.parseParameters(parameters);
    }

    static SearchParameters openingParameters() {
        return resolve(System.getProperty(ANALYZER_PROPERTY), Map.of());
    }

    static SearchParameters atScorer(LibraryInterface library) throws IOException, SQLException {
        if (!(library instanceof LibraryFile file)) throw new IOException("Study requires an empirical .elib library");
        Map<String,String> metadata = file.getMetadata();
        String requested = System.getProperty(ANALYZER_PROPERTY);
        SearchParameters result = resolve(requested, metadata);
        TreeMap<String,String> ignored = new TreeMap<>();
        for (String key : new String[]{"-instrument","-ptol","-ptolunits","-ftol","-ftolunits","-lftol","-lftolunits","-adjustTolerances"})
            if (metadata.containsKey(key)) ignored.put(key, metadata.get(key));
        Logger.logLine("STUDY_SEARCH_PARAMETERS requested=" + requested + "; effective=" + result.getInstrument()
            + "; precursor=" + result.getPrecursorTolerance() + "; fragment=" + result.getFragmentTolerance()
            + "; libraryFragment=" + result.getLibraryFragmentTolerance() + "; fragmentation=" + result.getFragType()
            + "; fragmentationSource=" + (metadata.get("-frag") == null || metadata.get("-frag").isBlank() ? "default" : "library")
            + "; ignoredLibrarySettings=" + ignored);
        Logger.logLine("STUDY_SEARCH_PARAMETER_MAP " + new TreeMap<>(result.toParameterMap()));
        return result;
    }
}
