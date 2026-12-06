package org.searlelab.context.io;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Options for the explicitly enabled fixed-window bootstrap mode. */
public record BootstrapOptions(Integer maxConcurrentPeptides, int seeds, int peptides, double rtHalfWindowMin,
		int entrapmentsPerTarget, Path outputDirectory, Double rtBufferSeconds) {
	static final int MAX_TARGET_DRAWS = 25_000;
	static final int MAX_ASSIGNMENT_ATTEMPTS = 100;
	static final int MAX_MATCHING_WORK = 200_000;
	private static final Set<String> FLAGS = Set.of("--window-mode", "--max-concurrent-peptides", "--seeds",
			"--peptides", "--rt-half-window-min", "--entrapments-per-target", "--output-directory", "--rt-buffer");

	public BootstrapOptions {
		if (outputDirectory == null || outputDirectory.toString().isBlank()) {
			throw new IllegalArgumentException("--output-directory is required in fixed mode");
		}
		if ((maxConcurrentPeptides != null && maxConcurrentPeptides <= 0) || seeds <= 0 || peptides <= 0
				|| entrapmentsPerTarget < 0) {
			throw new IllegalArgumentException("Counts must be positive; entrapments per target can be zero");
		}
		if (!(rtHalfWindowMin > 0 && 60 * rtHalfWindowMin < Float.MAX_VALUE)) {
			throw new IllegalArgumentException("--rt-half-window-min must be positive and finite");
		}
		if (rtBufferSeconds != null && (!Double.isFinite(rtBufferSeconds) || rtBufferSeconds < 0)) {
			throw new IllegalArgumentException("--rt-buffer must be finite and nonnegative (seconds per side)");
		}
		if ((long) peptides * (1L + entrapmentsPerTarget) > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("Requested assay row count exceeds the supported integer range");
		}
	}

	static BootstrapOptions parseNamed(String[] args) {
		Map<String, String> values = new HashMap<>();
		for (int i = 2; i < args.length; i += 2) {
			String flag = args[i];
			if (!FLAGS.contains(flag)) {
				throw new IllegalArgumentException("Unknown fixed-mode bootstrap option " + flag);
			}
			if (i + 1 == args.length || args[i + 1].isBlank() || args[i + 1].startsWith("--")) {
				throw new IllegalArgumentException("Missing value for " + flag);
			}
			if (values.putIfAbsent(flag, args[i + 1]) != null) {
				throw new IllegalArgumentException("Duplicate bootstrap option " + flag);
			}
		}
		if (!"fixed".equals(values.get("--window-mode"))) {
			throw new IllegalArgumentException("Named bootstrap options require --window-mode fixed");
		}
		String directory = values.get("--output-directory");
		return new BootstrapOptions(values.containsKey("--max-concurrent-peptides")
				? integer(values, "--max-concurrent-peptides", "0") : null,
				integer(values, "--seeds", "1"), integer(values, "--peptides", "100"),
				decimal(values, "--rt-half-window-min", "0.5"), integer(values, "--entrapments-per-target", "1"),
				directory == null ? null : Path.of(directory), values.containsKey("--rt-buffer")
						? decimal(values, "--rt-buffer", "0") : null);
	}

	private static int integer(Map<String, String> values, String flag, String fallback) {
		try {
			return Integer.parseInt(values.getOrDefault(flag, fallback));
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(flag + " requires an integer", e);
		}
	}

	private static double decimal(Map<String, String> values, String flag, String fallback) {
		try {
			return Double.parseDouble(values.getOrDefault(flag, fallback));
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(flag + " requires a number", e);
		}
	}
}
