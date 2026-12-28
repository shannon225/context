package org.searlelab.context.gui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.searlelab.context.datastructures.IsolationWindow;
import org.searlelab.context.io.IsolationWindowReader;

/** One target row of the mass list (peptide and charge) joined to what the confidence engine reported for it. */
public record ScheduledTarget(String peptide, byte charge, double mz, double rtMinutes, String protein, Double score,
		Double qValue, Double pep, Outcome outcome) {

	public enum Outcome {
		PASSED("Passed"), ABOVE_THRESHOLD("Above threshold"), LOST_TO_DECOY("Lost to decoy"), NOT_SCORED("Not scored");

		final String label;

		Outcome(String label) {
			this.label = label;
		}
	}

	/**
	 * Accounts for every scheduled target. Decoy and entrapment rows of the mass list are left out. The threshold is
	 * applied to the full-precision q-value, as the CLI does.
	 *
	 * @param referencePairs {@code <run>_reference.features.txt.pairs.tsv}, which names the target behind each winning decoy
	 */
	public static List<ScheduledTarget> read(File massList, File peptideReport, File referencePairs, float fdr) throws IOException {
		Map<String, Map<String, String>> reported = new HashMap<>();
		for (Map<String, String> row : readTable(peptideReport)) {
			String id = row.get("id");
			String precursor = id.substring(id.lastIndexOf(':') + 1).replaceFirst("#.*$", "");
			reported.put(precursor.replaceFirst("\\+(\\d+)$", "|$1"), row);
		}
		Set<String> lostToDecoy = new HashSet<>();
		for (Map<String, String> row : readTable(referencePairs)) {
			if ("-1".equals(row.get("Label"))) lostToDecoy.add(row.get("targetKey"));
		}

		List<ScheduledTarget> targets = new ArrayList<>();
		for (IsolationWindow window : IsolationWindowReader.parseMassList(massList.getPath())) {
			if (window.isDecoy()) continue;
			String key = window.getCompound() + "|" + window.getCharge();
			double rt = (window.getRtMin() + window.getRtMax()) / 120.0;
			Map<String, String> row = reported.get(key);
			if (row == null) {
				targets.add(new ScheduledTarget(window.getCompound(), window.getCharge(), window.getTargetMz(), rt, "", null,
						null, null, lostToDecoy.contains(key) ? Outcome.LOST_TO_DECOY : Outcome.NOT_SCORED));
			} else {
				double q = Double.parseDouble(row.get("q-value"));
				targets.add(new ScheduledTarget(window.getCompound(), window.getCharge(), window.getTargetMz(), rt,
						row.get("Proteins"), Double.valueOf(row.get("score")), q, Double.valueOf(row.get("posterior_error_prob")),
						q <= fdr ? Outcome.PASSED : Outcome.ABOVE_THRESHOLD));
			}
		}
		if (targets.isEmpty()) throw new IOException("No scheduled targets were read from " + massList);
		return targets;
	}

	private static List<Map<String, String>> readTable(File file) throws IOException {
		List<String> lines = Files.readAllLines(file.toPath());
		List<String> header = Arrays.asList(lines.get(0).split("\t", -1));
		List<Map<String, String>> rows = new ArrayList<>();
		for (String line : lines.subList(1, lines.size())) {
			String[] values = line.split("\t", -1);
			Map<String, String> row = new HashMap<>();
			for (int i = 0; i < Math.min(values.length, header.size()); i++) row.put(header.get(i), values[i]);
			rows.add(row);
		}
		return rows;
	}
}
