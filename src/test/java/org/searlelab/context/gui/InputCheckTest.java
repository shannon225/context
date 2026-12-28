package org.searlelab.context.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.searlelab.context.gui.RunPanel.Check;

public class InputCheckTest {

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private File write(String name, String text) throws IOException {
		File file = folder.newFile(name);
		Files.writeString(file.toPath(), text);
		return file;
	}

	private RunSettings settings(File acquisition, File library, File fasta, File massList) {
		return new RunSettings(RunSettings.Engine.PERCOLATOR, acquisition, library, fasta, massList,
				new File(folder.getRoot(), "out"), "run", 0.01f, 1, "q2pep", "", null, false);
	}

	private static List<String> problems(List<Check> checks) {
		return checks.stream().filter(Check::problem).map(Check::input).toList();
	}

	@Test
	public void acceptsUsableInputs() throws IOException {
		RunSettings settings = settings(write("run.dia", "x"), write("lib.elib", "x"), write("db.fasta", ">p\nPEPTIDEK\n"),
				write("assay.csv", "Compound,Formula,Adduct,m/z,z,RT,Window\nLPFPIIDDK,,,521.79,2,25.0,5.0\n"));
		assertEquals(List.of(), problems(InputCheck.check(settings, null)));
	}

	@Test
	public void namesEveryMissingInput() {
		List<String> problems = problems(InputCheck.check(settings(null, null, null, null), null));
		assertEquals(List.of("Acquisition", "Spectral library", "FASTA", "Mass list"), problems);
	}

	@Test
	public void namesMalformedInputs() throws IOException {
		RunSettings settings = settings(write("run.txt", "x"), write("lib.blib", "x"), write("db.fasta", "PEPTIDEK\n"),
				write("assay.csv", "Compound,Formula,Adduct,m/z,z,RT,Window\nLPFPIIDDK,,,not a number,2,25.0,5.0\n"));
		assertEquals(List.of("Acquisition", "Spectral library", "FASTA", "Mass list"),
				problems(InputCheck.check(settings, null)));
	}

	@Test
	public void aRawFileNeedsTheConverter() throws IOException {
		RunSettings settings = settings(write("run.raw", "x"), write("lib.elib", "x"), write("db.fasta", ">p\nPEPTIDEK\n"),
				write("assay.csv", "Compound,Formula,Adduct,m/z,z,RT,Window\nLPFPIIDDK,,,521.79,2,25.0,5.0\n"));
		assertEquals(List.of("Acquisition"), problems(InputCheck.check(settings, null)));
		assertTrue(problems(InputCheck.check(settings, new RawConverter(new File("java"), folder.getRoot()))).isEmpty());
	}
}
