package org.searlelab.context.gui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Converts a Thermo .raw file to .dia with an installed MSForest (the desktop program of MSRawJava). MSForest runs in its
 * own Java, because it needs a newer one than Context does.
 */
record RawConverter(File java, File msforest) {
	private static final String MAIN_CLASS = "org.searlelab.msrawjava.Main";
	/** MSRawJava 26.12 is compiled for Java 21. */
	private static final int JAVA_FEATURE = 21;

	/** {@code -Dcontext.msforest=<folder>} first, then the folders MSForest installs into. Null if none holds it. */
	static RawConverter find() {
		String chosen = System.getProperty("context.msforest");
		if (chosen != null) return in(new File(chosen));
		String home = System.getProperty("user.home");
		for (String folder : new String[] {"/Applications/MSForest", home + "/Applications/MSForest",
				"C:\\Program Files\\MSForest"}) {
			RawConverter found = in(new File(folder));
			if (found != null) return found;
		}
		return null;
	}

	/** Null unless the folder holds MSForest and a Java that can run it. */
	static RawConverter in(File folder) {
		String[] jars = new File(folder, "lib").list((dir, name) -> name.startsWith("msrawjava-core") && name.endsWith(".jar"));
		if (jars == null || jars.length == 0) return null;
		for (String bundled : new String[] {".install4j/jre.bundle/Contents/Home/bin/java", "jre/bin/java", "jre/bin/java.exe"}) {
			File java = new File(folder, bundled);
			if (java.isFile()) return new RawConverter(java, folder);
		}
		if (Runtime.version().feature() < JAVA_FEATURE) return null;
		return new RawConverter(new File(System.getProperty("java.home"), "bin/java"), folder);
	}

	static boolean needed(File acquisition) {
		return acquisition.getName().toLowerCase(Locale.ROOT).endsWith(".raw");
	}

	static File converted(File raw, File outputDirectory) {
		String name = raw.getName();
		return new File(outputDirectory, name.substring(0, name.lastIndexOf('.')) + ".dia");
	}

	List<String> command(File raw, File intoFolder) {
		return new ArrayList<>(List.of(java.getPath(), "-cp", new File(msforest, "lib").getPath() + File.separator + "*",
				MAIN_CLASS, "--format", "dia", "--output", intoFolder.getPath(), "--batch", "--no-ansi", raw.getPath()));
	}

	/**
	 * Writes {@link #converted} and returns it. An existing file is never replaced. MSRawJava can exit with 0 after
	 * converting nothing, so the output file is what shows success.
	 */
	File convert(File raw, File outputDirectory, ProcessRunner runner, Consumer<String> log)
			throws IOException, InterruptedException {
		File target = converted(raw, outputDirectory);
		if (target.exists()) {
			throw new IOException(target + " already exists. Choose it as the acquisition, or choose another output folder.");
		}
		Files.createDirectories(outputDirectory.toPath());
		Path partial = Files.createTempDirectory(outputDirectory.toPath(), "converting-");
		try {
			int exit = runner.run(command(raw, partial.toFile()), log);
			File[] written = partial.toFile().listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".dia"));
			if (exit != 0 || written == null || written.length != 1 || written[0].length() == 0) {
				throw new IOException("MSForest did not convert " + raw.getName() + " (exit code " + exit + "). See the console.");
			}
			Files.move(written[0].toPath(), target.toPath());
			return target;
		} finally {
			delete(partial.toFile());
		}
	}

	/** Removes the folder this conversion made. */
	private static void delete(File file) throws IOException {
		File[] children = file.listFiles();
		if (children != null) for (File child : children) delete(child);
		Files.deleteIfExists(file.toPath());
	}
}
