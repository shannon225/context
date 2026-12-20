package org.searlelab.context.io;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import edu.washington.gs.maccoss.encyclopedia.algorithms.percolator.PercolatorPeptide;

public class FeatureIdsTest {
	@Rule public TemporaryFolder folder = new TemporaryFolder();

	private static final String HEADER = "id\tLabel\tprimary\tsequence";

	private File write(String name, String... rows) throws Exception {
		File file = new File(folder.getRoot(), name);
		Files.write(file.toPath(), (HEADER + "\n" + String.join("\n", rows) + "\n").getBytes());
		return file;
	}

	@Test
	public void baseIdRemovesOnlyTheDuplicateMarker() {
		assertEquals("run:500.1:PEPTIDEK+2", FeatureIds.baseId("run:500.1#3:PEPTIDEK+2"));
		assertEquals("run:500.1:PEPTIDEK+2", FeatureIds.baseId("run:500.1:PEPTIDEK+2"));
		assertEquals("run#a:500.1:PEPTIDEK+2", FeatureIds.baseId("run#a:500.1:PEPTIDEK+2"));
	}

	@Test
	public void makeUniqueKeepsFirstIdAndMarksRepeatsParseably() throws Exception {
		File file = write("f.txt", "run:500.1:PEPTIDEK+2\t1\t0.5\tPEPTIDEK", "run:500.1:PEPTIDEK+2\t1\t0.7\tPEPTIDEK",
				"run:500.1:PEPTIDEK+2\t1\t0.6\tPEPTIDEK", "run:501.1:decoyPEPTIDEK+2\t-1\t0.1\tPEPTIDEK");

		assertEquals(2, FeatureIds.makeUnique(file));
		List<String> lines = Files.readAllLines(file.toPath());
		assertEquals("run:500.1:PEPTIDEK+2\t1\t0.5\tPEPTIDEK", lines.get(1));
		assertEquals("run:500.1#2:PEPTIDEK+2\t1\t0.7\tPEPTIDEK", lines.get(2));
		assertEquals("run:500.1#3:PEPTIDEK+2\t1\t0.6\tPEPTIDEK", lines.get(3));
		assertEquals(4, lines.stream().skip(1).map(l -> l.split("\t")[0]).distinct().count());
		assertEquals("PEPTIDEK", PercolatorPeptide.getPeptideSequence("run:500.1#3:PEPTIDEK+2"));
		assertEquals(2, PercolatorPeptide.getCharge("run:500.1#3:PEPTIDEK+2"));
		assertEquals(0, FeatureIds.makeUnique(file));
	}

	@Test
	public void bestPerCandidateKeepsHighestPrimaryUnderTheBaseId() throws Exception {
		File file = write("f.txt", "run:500.1:PEPTIDEK+2\t1\t0.5\tPEPTIDEK", "run:500.1#2:PEPTIDEK+2\t1\t0.7\tPEPTIDEK",
				"run:501.1:decoyPEPTIDEK+2\t-1\t0.1\tPEPTIDEK");
		File out = new File(folder.getRoot(), "best/f.txt");

		assertEquals(1, FeatureIds.bestPerCandidate(file, out));
		List<String> lines = Files.readAllLines(out.toPath());
		assertEquals(3, lines.size());
		assertEquals("run:500.1:PEPTIDEK+2\t1\t0.7\tPEPTIDEK", lines.get(1));
		assertTrue(lines.get(2).startsWith("run:501.1:decoyPEPTIDEK+2"));
	}
}
