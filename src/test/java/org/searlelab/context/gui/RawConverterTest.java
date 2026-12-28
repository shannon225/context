package org.searlelab.context.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** A shell script stands in for MSForest's Java; a real conversion is checked by hand. */
public class RawConverterTest {

	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	/** The script's arguments are those of {@link RawConverter#command}: the output folder is the seventh. */
	private RawConverter standIn(String body) throws IOException {
		assumeFalse(System.getProperty("os.name").startsWith("Windows"));
		File script = folder.newFile("java");
		Files.writeString(script.toPath(), "#!/bin/sh\n" + body + "\n");
		assertTrue(script.setExecutable(true));
		return new RawConverter(script, folder.getRoot());
	}

	private File convert(RawConverter converter, File output) throws IOException, InterruptedException {
		return converter.convert(folder.newFile("run.raw"), output, new ProcessRunner(), line -> {
		});
	}

	@Test
	public void movesTheConvertedFileIntoTheOutputFolder() throws Exception {
		File output = new File(folder.getRoot(), "out");
		File converted = convert(standIn("echo data > \"$7/run.dia\""), output);
		assertEquals(new File(output, "run.dia"), converted);
		assertEquals("data\n", Files.readString(converted.toPath()));
		assertEquals(1, output.list().length);
	}

	@Test(expected = IOException.class)
	public void exitZeroWithoutAFileIsAFailure() throws Exception {
		convert(standIn("exit 0"), folder.newFolder("out"));
	}

	@Test
	public void aFailedConversionLeavesNothingBehind() throws Exception {
		File output = folder.newFolder("out");
		try {
			convert(standIn("echo half > \"$7/run.dia\"; exit 1"), output);
			throw new AssertionError("expected a failure");
		} catch (IOException expected) {
			assertEquals(0, output.list().length);
		}
	}

	@Test
	public void neverReplacesAnExistingFile() throws Exception {
		File output = folder.newFolder("out");
		File existing = new File(output, "run.dia");
		Files.writeString(existing.toPath(), "keep");
		try {
			convert(standIn("echo new > \"$7/run.dia\""), output);
			throw new AssertionError("expected a failure");
		} catch (IOException expected) {
			assertEquals("keep", Files.readString(existing.toPath()));
		}
	}

	@Test
	public void aFolderWithoutMsrawjavaIsNotAConverter() {
		assertNull(RawConverter.in(folder.getRoot()));
		assertFalse(RawConverter.needed(new File("run.dia")));
		assertTrue(RawConverter.needed(new File("run.RAW")));
		assertEquals(new ArrayList<>(java.util.List.of("--format", "dia")),
				new ArrayList<>(new RawConverter(new File("java"), new File("m")).command(new File("a.raw"), new File("o"))
						.subList(4, 6)));
	}
}
