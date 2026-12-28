package org.searlelab.context.gui;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.searlelab.context.Context;
import org.searlelab.context.io.RawFiles;

/** One job: convert a .raw file if need be, then run {@code context features} in its own process. */
record FeatureWorker(RawConverter converter, Consumer<String> log) implements JobQueue.Worker {

	@Override
	public void run(JobQueue.Entry entry, Runnable changed) throws IOException, InterruptedException {
		RunSettings settings = entry.settings;
		File acquisition = settings.acquisition();
		if (RawConverter.needed(acquisition)) {
			if (converter == null) throw new IOException("MSForest was not found, so the .raw file cannot be converted.");
			entry.message = "Converting .raw";
			changed.run();
			acquisition = converter.convert(acquisition, settings.outputDirectory(), entry.runner, log);
		}
		List<String> command = new ArrayList<>(List.of(new File(System.getProperty("java.home"), "bin/java").getPath()));
		// The child gets the same memory limit and options as the window, such as -Xmx.
		for (String option : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
			if (option.startsWith("-X") || option.startsWith("-D")) command.add(option);
		}
		command.addAll(List.of("-cp", System.getProperty("java.class.path"), Context.class.getName()));
		command.addAll(settings.featureArguments(acquisition));
		entry.message = "Preparing the library";
		changed.run();
		int exit = entry.runner.run(command, line -> {
			log.accept(line);
			if (follow(entry, line)) changed.run();
		});
		if (exit != 0) throw new IOException("Feature scoring stopped with exit code " + exit + ". See the console.");
		File reference = new File(RawFiles.baseName(acquisition) + "_reference.features.txt");
		File background = new File(RawFiles.baseName(acquisition) + "_background.features.txt");
		if (!reference.isFile() || !background.isFile()) {
			throw new IOException("Feature scoring ended without writing " + reference.getName() + " and " + background.getName());
		}
		entry.message = "Features scored";
	}

	/** Updates the entry from a log line; true if something shown has changed. */
	static boolean follow(JobQueue.Entry entry, String line) {
		RunStage stage = RunStage.after(entry.stage, line);
		boolean moved = stage != entry.stage;
		entry.stage = stage;
		if (moved) entry.message = stage.title;
		if (!line.matches("\\d{1,3}%\\t.*")) return moved;
		int percent = line.indexOf('%');
		entry.fraction = Math.min(1, Integer.parseInt(line.substring(0, percent)) / 100.0);
		entry.message = line.replace("%\t", "%, ");
		return true;
	}
}
