package org.searlelab.context.gui;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Everything the setup form collects, and the Context command line it stands for. */
public record RunSettings(Engine engine, File acquisition, File library, File fasta, File massList, File outputDirectory,
		String prefix, float fdr, int seed, String pepMethod, String pyIsoPEP, File predictionStore,
		boolean clearStaleStoreLock) {

	public enum Engine {
		PERCOLATOR("percolator", "Percolator", "percolator"), MPROPHET("mprophet", "mProphet", "context-mprophet");

		final String command;
		final String label;
		final String outputFolder;

		Engine(String command, String label, String outputFolder) {
			this.command = command;
			this.label = label;
			this.outputFolder = outputFolder;
		}
	}

	/** Arguments for {@code Context.main}. The GUI is to run these as a child process, so it and the CLI do the same run. */
	public List<String> toArguments() {
		List<String> arguments = new ArrayList<>(List.of(engine.command, "-i", acquisition.getPath(), "-l", library.getPath(),
				"-f", fasta.getPath(), "-massList", massList.getPath(), "-o", outputDirectory.getPath(), "-prefix", prefix,
				"-fdr", Float.toString(fdr), "-seed", Integer.toString(seed)));
		if (engine == Engine.PERCOLATOR) {
			arguments.addAll(List.of("--pepMethod", pepMethod));
			if (!pyIsoPEP.isBlank()) arguments.addAll(List.of("-pyisopep", pyIsoPEP));
		}
		if (predictionStore != null) arguments.addAll(List.of("--prediction-store", predictionStore.getPath()));
		if (clearStaleStoreLock) arguments.addAll(List.of("--clear-stale-store-lock", "true"));
		return arguments;
	}

	/** Arguments for the {@code features} command, on {@code acquisition} or the file converted from it. */
	public List<String> featureArguments(File acquisition) {
		List<String> arguments = new ArrayList<>(List.of("features", acquisition.getPath(), library.getPath(), fasta.getPath(),
				massList.getPath()));
		if (predictionStore != null) arguments.addAll(List.of("--prediction-store", predictionStore.getPath()));
		if (clearStaleStoreLock) arguments.addAll(List.of("--clear-stale-store-lock", "true"));
		return arguments;
	}

	public File peptideReport() {
		return new File(new File(outputDirectory, engine.outputFolder), prefix + ".peptide.reference.txt");
	}
}
