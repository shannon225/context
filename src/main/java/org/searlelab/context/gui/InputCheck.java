package org.searlelab.context.gui;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.context.gui.RunPanel.Check;
import org.searlelab.context.io.IsolationWindowReader;
import org.searlelab.context.io.RawFiles;

/** Looks at each input before a run, so that a problem is reported by name and not part way through. */
final class InputCheck {

	private InputCheck() {
	}

	static List<Check> check(RunSettings settings, RawConverter converter) {
		List<Check> checks = new ArrayList<>();
		checks.add(acquisition(settings.acquisition(), settings.outputDirectory(), converter));
		checks.add(library(settings.library()));
		checks.add(fasta(settings.fasta()));
		checks.add(massList(settings.massList()));
		checks.add(outputFolder(settings.outputDirectory()));
		if (settings.prefix().isBlank() || settings.prefix().contains("/") || settings.prefix().contains("\\")) {
			checks.add(problem("Run name", "Give a name without / or \\"));
		}
		if (!(settings.fdr() > 0 && settings.fdr() < 1)) checks.add(problem("FDR threshold", "Must be between 0 and 1"));
		return checks;
	}

	private static Check acquisition(File file, File outputDirectory, RawConverter converter) {
		String input = "Acquisition";
		if (file == null || !file.exists()) return missing(input, file);
		if (!RawFiles.isRecognised(file.getName())) return problem(input, "Choose a .raw, .d, .dia or .mzML file");
		if (!RawConverter.needed(file)) return found(input, file.getName() + " can be read directly");
		if (converter == null) {
			return problem(input, "A .raw file needs MSForest, which was not found. Install it, or choose a .dia or .mzML file.");
		}
		if (outputDirectory != null && RawConverter.converted(file, outputDirectory).exists()) {
			return problem(input, "Already converted in the output folder. Choose that .dia file, or another folder.");
		}
		return found(input, ".raw file, MSForest will convert it to .dia in the output folder");
	}

	private static Check library(File file) {
		String input = "Spectral library";
		if (file == null || !file.isFile()) return missing(input, file);
		String name = file.getName().toLowerCase(Locale.ROOT);
		return name.endsWith(".elib") || name.endsWith(".dlib") ? found(input, file.getName())
				: problem(input, "Choose a .elib or .dlib file");
	}

	private static Check fasta(File file) {
		String input = "FASTA";
		if (file == null || !file.isFile()) return missing(input, file);
		try (BufferedReader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.ISO_8859_1)) {
			String line = reader.readLine();
			while (line != null && line.isBlank()) line = reader.readLine();
			return line != null && line.startsWith(">") ? found(input, file.getName())
					: problem(input, "Not a FASTA file: it does not start with a > line");
		} catch (IOException e) {
			return problem(input, "Could not be read: " + e.getMessage());
		}
	}

	private static Check massList(File file) {
		String input = "Mass list";
		if (file == null || !file.isFile()) return missing(input, file);
		List<IsolationWindow> windows;
		try {
			windows = IsolationWindowReader.parseMassList(file.getPath());
		} catch (RuntimeException e) {
			// The reader reports a wrong extension, a short row or a bad number this way.
			return problem(input, "Could not be read: " + e.getMessage());
		}
		if (windows.isEmpty()) return problem(input, "No peptides found");
		Set<String> targets = new HashSet<>();
		for (IsolationWindow window : windows) {
			if (!window.isDecoy()) targets.add(window.getCompound() + "|" + window.getCharge());
		}
		if (targets.isEmpty()) return problem(input, "No targets: every row is marked as a decoy");
		return found(input, targets.size() + " scheduled targets (peptide and charge)");
	}

	private static Check outputFolder(File folder) {
		String input = "Output folder";
		if (folder == null) return missing(input, null);
		File existing = folder.getAbsoluteFile();
		while (existing != null && !existing.exists()) existing = existing.getParentFile();
		if (existing == null || !existing.isDirectory() || !existing.canWrite()) return problem(input, "Cannot write to " + folder);
		return found(input, folder.getName());
	}

	private static Check missing(String input, File file) {
		return problem(input, file == null ? "Not chosen" : "Not found: " + file);
	}

	private static Check problem(String input, String finding) {
		return new Check(input, finding, true);
	}

	private static Check found(String input, String finding) {
		return new Check(input, finding, false);
	}
}
