package org.searlelab.context.io;

import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import edu.washington.gs.maccoss.encyclopedia.datastructures.SearchParameters;
import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryFile;
import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryInterface;
import edu.washington.gs.maccoss.encyclopedia.filereaders.SearchParameterParser;
import edu.washington.gs.maccoss.encyclopedia.utils.Logger;

/**
 * Chooses the instrument and mass tolerances for the feature search: the EncyclopeDIA defaults (10 ppm,
 * Orbitrap/Orbitrap), then the values recorded in the library's metadata, then any explicit overrides.
 */
final class SearchToleranceSettings {
	static final List<String> KEYS = List.of("-instrument", "-ftol", "-ftolunits", "-ptol", "-ptolunits", "-lftol",
			"-lftolunits");

	private SearchToleranceSettings() {
	}

	static SearchParameters resolve(LibraryInterface library, boolean useLibraryParameters, Map<String, String> overrides)
			throws IOException, SQLException {
		HashMap<String, String> parameters = SearchParameterParser.getDefaultParameters();
		if (useLibraryParameters) {
			boolean found = false;
			if (library instanceof LibraryFile file) {
				Map<String, String> metadata = file.getMetadata();
				for (String key : KEYS) {
					String value = metadata.get(key);
					if (value != null && !value.isBlank()) {
						parameters.put(key, value.trim());
						found = true;
					}
				}
			}
			if (!found) Logger.logLine("The library records no instrument or tolerance parameters; using the defaults.");
		}
		parameters.putAll(overrides);
		SearchParameters resolved = SearchParameterParser.parseParameters(parameters);
		Logger.logLine("Search parameters: instrument " + resolved.getInstrument() + ", precursor tolerance "
				+ resolved.getPrecursorTolerance() + ", fragment tolerance " + resolved.getFragmentTolerance()
				+ ", library fragment tolerance " + resolved.getLibraryFragmentTolerance()
				+ (useLibraryParameters ? " (library values where recorded)" : "")
				+ (overrides.isEmpty() ? "" : "; explicit overrides " + overrides));
		return resolved;
	}
}
