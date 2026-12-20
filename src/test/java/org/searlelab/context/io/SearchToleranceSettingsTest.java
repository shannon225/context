package org.searlelab.context.io;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.Map;
import java.util.Objects;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import edu.washington.gs.maccoss.encyclopedia.datastructures.SearchParameters;
import edu.washington.gs.maccoss.encyclopedia.filereaders.LibraryFile;

public class SearchToleranceSettingsTest {
	@Rule public TemporaryFolder temp = new TemporaryFolder();

	private LibraryFile ionTrapLibrary() throws Exception {
		LibraryFile file = library();
		file.addMetadata(Map.of("-instrument", "Iontrap/Iontrap", "-ftol", "0.4", "-ftolunits", "AMU", "-ptol", "0.4",
				"-ptolunits", "AMU", "-lftol", "0.4", "-lftolunits", "AMU"));
		return file;
	}

	@Test
	public void aLibraryWithoutRecordedParametersKeepsTheDefaults() throws Exception {
		LibraryFile library = library();
		try {
			SearchParameters parameters = SearchToleranceSettings.resolve(library, true, Map.of());
			assertEquals(0.005, parameters.getFragmentTolerance().getTolerance(500.0), 1e-9);
			assertTrue(parameters.getInstrument().toString().contains("Orbitrap"));
		} finally {
			library.close();
		}
	}

	private LibraryFile library() throws Exception {
		File copy = temp.newFile("library.elib");
		try (var in = Objects.requireNonNull(getClass().getResourceAsStream("/org/searlelab/context/io/IL2_and_IL15_Combo.elib"))) {
			Files.copy(in, copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}
		LibraryFile file = new LibraryFile();
		file.openFile(copy);
		return file;
	}

	@Test
	public void takesTheIonTrapSettingsRecordedInTheLibrary() throws Exception {
		LibraryFile library = ionTrapLibrary();
		try {
			SearchParameters parameters = SearchToleranceSettings.resolve(library, true, Map.of());
			assertEquals(0.4, parameters.getFragmentTolerance().getTolerance(500.0), 1e-9);
			assertEquals(0.4, parameters.getPrecursorTolerance().getTolerance(500.0), 1e-9);
			assertTrue(parameters.getFragmentTolerance().toString().toLowerCase().contains("amu"));
			assertTrue(parameters.getInstrument().toString().contains("Iontrap"));
		} finally {
			library.close();
		}
	}

	@Test
	public void explicitValuesBeatTheLibraryAndTheLibraryCanBeIgnored() throws Exception {
		LibraryFile library = ionTrapLibrary();
		try {
			SearchParameters overridden = SearchToleranceSettings.resolve(library, true, Map.of("-ftol", "0.7"));
			assertEquals(0.7, overridden.getFragmentTolerance().getTolerance(500.0), 1e-9);
			assertEquals(0.4, overridden.getPrecursorTolerance().getTolerance(500.0), 1e-9);

			SearchParameters defaults = SearchToleranceSettings.resolve(library, false, Map.of());
			assertEquals(0.005, defaults.getFragmentTolerance().getTolerance(500.0), 1e-9);
			assertTrue(defaults.getFragmentTolerance().toString().toLowerCase().contains("ppm"));
		} finally {
			library.close();
		}
	}
}
