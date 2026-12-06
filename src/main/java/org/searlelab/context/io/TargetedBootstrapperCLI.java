package org.searlelab.context.io;

import java.util.Arrays;

public class TargetedBootstrapperCLI {
	private static final int DEFAULT_MAX_SEED = 1;
	private static final int DEFAULT_NUMBER_OF_PEPTIDES = 100;
	private static final float DEFAULT_WINDOW_WIDTH_RT = 0.50f;
	private static final double DEFAULT_HALF_WINDOW_WIDTH_MZ = 1.0;
	private static final int DEFAULT_TRAP_PER_TARGET = 1;

	private static final String USAGE = """
			Usage: bootstrap <library> <acquisition.dia>
			  [seeds] [peptides] [rt-half-window-min] [mz-half-window] [entrapments-per-target]
			Or use only named options after the two paths:
			  --window-mode fixed --output-directory <fresh path>
			  [--seeds 1] [--peptides 100] [--rt-half-window-min 0.5]
			  [--entrapments-per-target 1] [--rt-buffer <seconds per side>]
			  [--max-concurrent-peptides <positive integer>]
			Without --rt-buffer, use the library expected peak width or 2.5% of the gradient per side.
			The optional concurrency cap counts simultaneous targets across all fractions.
			""";

	public static void main(String[] args) throws Throwable {

		if (args.length >= 3 && Arrays.stream(args, 2, args.length).anyMatch(arg -> arg.startsWith("--"))) {
			new TargetedBootstrapper().execute(args[0], args[1], BootstrapOptions.parseNamed(args));
			return;
		}

		if (args.length == 1 && (args[0].equals("-h") || args[0].equals("--help"))) {
			System.out.print(USAGE);
			return;
		}
		if (args.length < 2 || args.length > 7) {
			System.err.print(USAGE);
			System.exit(1);
		}

		String libraryPath = args[0];
		String rawFilePath = args[1];

		// Default parameters
		int seed = DEFAULT_MAX_SEED;
		int numberOfPeptides = DEFAULT_NUMBER_OF_PEPTIDES; // number of Peptides per assay
		float halfWindowWidthRT = DEFAULT_WINDOW_WIDTH_RT;
		double halfWindowWidthMz = DEFAULT_HALF_WINDOW_WIDTH_MZ;
		int trapPerTarget = DEFAULT_TRAP_PER_TARGET; // Default if there isn't a flag for using traps

		// Parameters as input
		if (args.length >= 3) {
			seed = Integer.parseInt(args[2]);
		}

		if (args.length >= 4) {
			numberOfPeptides = Integer.parseInt(args[3]);
		}

		if (args.length >= 5) {
			halfWindowWidthRT = Float.parseFloat(args[4]);
		}

		if (args.length >= 6) {
			halfWindowWidthMz = Double.parseDouble(args[5]);
		}
		
		if (args.length >= 7) {
			trapPerTarget = Integer.parseInt(args[6]);
		}
	

		TargetedBootstrapper bootstrapper = new TargetedBootstrapper();
		bootstrapper.execute(libraryPath, rawFilePath, seed, numberOfPeptides, halfWindowWidthRT,
				halfWindowWidthMz, trapPerTarget);

	}

}
