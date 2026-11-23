package org.searlelab.context.io;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Options for the explicitly enabled window-aware bootstrap mode. */
public record BootstrapOptions(WindowMode mode, int maxConcurrentPeptides, int seeds, int peptides,
		double rtHalfWindowMin, int entrapmentsPerTarget, Path outputDirectory, int maxTargetDraws,
		int maxAssignmentAttempts, int maxMatchingWork) {
	static final double MASS_GUARD_MZ = 0.25;
	static final double TIME_GUARD_SECONDS = 15;
	private static final Set<String> FLAGS = Set.of("--window-mode", "--max-concurrent-peptides", "--seeds",
			"--peptides", "--rt-half-window-min", "--entrapments-per-target", "--output-directory",
			"--max-target-draws", "--max-assignment-attempts", "--max-matching-work");

	public enum WindowMode {
		M1("m1", 0), M1_EDGE03("m1-edge03", 0.3);

		final String cliName;
		final double minEdgeMz;

		WindowMode(String cliName, double minEdgeMz) {
			this.cliName = cliName;
			this.minEdgeMz = minEdgeMz;
		}

		static WindowMode parse(String name) {
			for (WindowMode candidate : values()) {
				if (candidate.cliName.equals(name)) {
					return candidate;
				}
			}
			throw new IllegalArgumentException("--window-mode must be m1 or m1-edge03");
		}
	}

	public BootstrapOptions {
		if (mode == null || outputDirectory == null || outputDirectory.toString().isBlank()) {
			throw new IllegalArgumentException("Window mode and an explicit output directory are required");
		}
		if (maxConcurrentPeptides <= 0 || seeds <= 0 || peptides <= 0 || maxTargetDraws <= 0
				|| maxAssignmentAttempts <= 0 || maxMatchingWork <= 0 || entrapmentsPerTarget < 0) {
			throw new IllegalArgumentException("Counts and work limits must be positive; entrapments per target can be zero");
		}
		if (!(rtHalfWindowMin > 0 && rtHalfWindowMin * 60 < Float.MAX_VALUE)) {
			throw new IllegalArgumentException("--rt-half-window-min must be positive and finite");
		}
		if ((long) peptides * (1L + entrapmentsPerTarget) > Integer.MAX_VALUE) {
			throw new IllegalArgumentException("Requested assay row count exceeds the supported integer range");
		}
	}

	static BootstrapOptions parseNamed(String[] args) {
		Map<String, String> values = new HashMap<>();
		for (int i = 2; i < args.length; i += 2) {
			String flag = args[i];
			if (!flag.startsWith("--")) {
				throw new IllegalArgumentException("Use only named options after the two paths in window-aware mode: " + flag);
			}
			if (!FLAGS.contains(flag)) {
				throw new IllegalArgumentException("Unknown bootstrap option " + flag);
			}
			if (i + 1 == args.length || args[i + 1].startsWith("--")) {
				throw new IllegalArgumentException("Missing value for " + flag);
			}
			if (values.putIfAbsent(flag, args[i + 1]) != null) {
				throw new IllegalArgumentException("Duplicate bootstrap option " + flag);
			}
		}
		return new BootstrapOptions(WindowMode.parse(required(values, "--window-mode")),
				integer(values, "--max-concurrent-peptides", null), integer(values, "--seeds", "1"),
				integer(values, "--peptides", "100"), minutes(values), integer(values, "--entrapments-per-target", "1"),
				Path.of(required(values, "--output-directory")), integer(values, "--max-target-draws", "25000"),
				integer(values, "--max-assignment-attempts", "100"), integer(values, "--max-matching-work", "200000"));
	}

	private static String required(Map<String, String> values, String flag) {
		String value = values.get(flag);
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("Required bootstrap option " + flag);
		}
		return value;
	}

	private static int integer(Map<String, String> values, String flag, String defaultValue) {
		String value = defaultValue == null ? required(values, flag) : values.getOrDefault(flag, defaultValue);
		try {
			return Integer.parseInt(value);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(flag + " requires an integer: " + value, e);
		}
	}

	private static double minutes(Map<String, String> values) {
		String value = values.getOrDefault("--rt-half-window-min", "0.5");
		try {
			return Double.parseDouble(value);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("--rt-half-window-min requires a number: " + value, e);
		}
	}
}
