package org.searlelab.context.io;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Feature ids are {@code run:windowMz:sequence+charge}. Scheduled data (e.g. PRM) can repeat an isolation window, which
 * repeats the id for the same candidate. Percolator receives every row under a unique id: the first occurrence keeps its
 * id and later ones get {@code #n} appended to the window field ({@code run:windowMz#2:sequence+charge}), which the
 * Encyclopedia id parsers still read. mProphet receives one row per candidate, the highest {@code primary}.
 */
public final class FeatureIds {
	private FeatureIds() {
	}

	/** The id without any {@code #n} duplicate marker. */
	public static String baseId(String id) {
		int sequenceColon = id.lastIndexOf(':');
		if (sequenceColon < 1) return id;
		int mark = id.lastIndexOf('#', sequenceColon);
		if (mark < 0 || mark + 1 >= sequenceColon) return id;
		for (int i = mark + 1; i < sequenceColon; i++) {
			if (!Character.isDigit(id.charAt(i))) return id;
		}
		return id.substring(0, mark) + id.substring(sequenceColon);
	}

	static String withOccurrence(String id, int occurrence) {
		if (occurrence <= 1) return id;
		int sequenceColon = id.lastIndexOf(':');
		if (sequenceColon < 1) throw new IllegalArgumentException("Not a feature id: " + id);
		return id.substring(0, sequenceColon) + "#" + occurrence + id.substring(sequenceColon);
	}

	private static String firstCell(String line) {
		int tab = line.indexOf('\t');
		return tab < 0 ? line : line.substring(0, tab);
	}

	private static String replaceFirstCell(String line, String id) {
		int tab = line.indexOf('\t');
		return tab < 0 ? id : id + line.substring(tab);
	}

	/** Rewrites the file in place so every id is unique; returns how many rows were renamed. */
	public static int makeUnique(File featureFile) throws IOException {
		File temporary = File.createTempFile("context-ids-", ".tmp", featureFile.getAbsoluteFile().getParentFile());
		int renamed = 0;
		try {
			HashMap<String, Integer> seen = new HashMap<>();
			try (BufferedReader reader = Files.newBufferedReader(featureFile.toPath(), StandardCharsets.UTF_8);
					BufferedWriter writer = Files.newBufferedWriter(temporary.toPath(), StandardCharsets.UTF_8)) {
				String header = reader.readLine();
				if (header == null) throw new IOException("Empty feature file: " + featureFile);
				writer.write(header);
				writer.newLine();
				String line;
				while ((line = reader.readLine()) != null) {
					String id = firstCell(line);
					String unique = id;
					int occurrence = seen.merge(id, 1, Integer::sum);
					if (occurrence > 1) {
						do {
							unique = withOccurrence(id, occurrence);
							if (seen.containsKey(unique)) occurrence++;
						} while (seen.containsKey(unique));
						seen.put(unique, 1);
						renamed++;
						line = replaceFirstCell(line, unique);
					}
					writer.write(line);
					writer.newLine();
				}
			}
			if (renamed > 0) {
				Files.move(temporary.toPath(), featureFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(temporary.toPath());
		}
		return renamed;
	}

	/**
	 * Writes {@code output} with one row per base id: the highest {@code primary}, earliest row on a tie, under the
	 * base id. Rows keep the order in which each candidate first appeared. Returns how many rows were removed.
	 */
	public static int bestPerCandidate(File input, File output) throws IOException {
		String header;
		int primary;
		List<String> order = new ArrayList<>();
		HashMap<String, String> bestLine = new HashMap<>();
		HashMap<String, Float> bestScore = new HashMap<>();
		int rows = 0;
		try (BufferedReader reader = Files.newBufferedReader(input.toPath(), StandardCharsets.UTF_8)) {
			header = reader.readLine();
			if (header == null) throw new IOException("Empty feature file: " + input);
			primary = java.util.Arrays.asList(header.split("\t", -1)).indexOf("primary");
			if (primary < 0) throw new IOException(input + ": required column was not found in the feature file: primary");
			String line;
			while ((line = reader.readLine()) != null) {
				rows++;
				String[] cells = line.split("\t", -1);
				if (primary >= cells.length) throw new IOException(input + ": truncated row " + (rows + 1));
				String base = baseId(cells[0]);
				float score = Float.parseFloat(cells[primary]);
				Float previous = bestScore.get(base);
				if (previous == null) order.add(base);
				if (previous == null || score > previous) {
					bestScore.put(base, score);
					bestLine.put(base, replaceFirstCell(line, base));
				}
			}
		}
		if (output.getAbsoluteFile().getParentFile() != null) {
			Files.createDirectories(output.getAbsoluteFile().getParentFile().toPath());
		}
		try (BufferedWriter writer = Files.newBufferedWriter(output.toPath(), StandardCharsets.UTF_8)) {
			writer.write(header);
			writer.newLine();
			for (String base : order) {
				writer.write(bestLine.get(base));
				writer.newLine();
			}
		}
		return rows - order.size();
	}
}
