package org.searlelab.context.gui;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;

import org.searlelab.context.gui.RunPanel.Check;

/**
 * CTX-022 mock. Drives the real window with a finished run of the 50-peptide mouse curve instead of the pipeline: the
 * counts and table come from that run's own output files, the stages replay lines from its log, and nothing is searched.
 *
 * <pre>
 * ContextGuiMock &lt;context_no_traps folder&gt;                 open the window; Add Acquisition replays the run
 * ContextGuiMock &lt;context_no_traps folder&gt; &lt;image folder&gt;  write the mockup images
 * </pre>
 */
public final class ContextGuiMock {
	private static final String RUN = "20240417_P5_Neo_ES75150_100ngCurve_10perc_IL_50pep_PRM_2mz_60min_01";
	private static final Dimension SIZE = new Dimension(1280, 810);

	/** Log lines from the features and percolator stages of this run (2026-11-24), with folders shortened. */
	private static final String[] LOG = {
			"[18:59:58] Search parameters: instrument Iontrap/Iontrap, precursor tolerance 0.4 AMU, fragment tolerance 0.4 AMU",
			"[18:59:59] Reading standard formated FASTA database",
			"[19:00:01] Reusing verified shared working library: IL2_and_IL15_Combo_2fe91e14d384.elib",
			"[19:00:08] Calculating features...",
			"[19:00:08] EncyclopeDIATwo decoy strategy: PREDICTED (mapped=29829/29829, missing=0, ambiguous=0)",
			"[19:00:08] Processing precursors scans...",
			"44%\tWorking on 548.6 to 550.6 m/z",
			"[19:03:08] Processing 548.6 to 550.6 m/z, (1.4573328 second duty cycle), 681 MS/MS",
			"45%\tWorking on 549.6 to 551.6 m/z",
			"[19:03:10] 101 peptides remaining for 549.6 to 551.6...",
			"45%\tWorking on 550.3 to 552.3 m/z",
			"[19:07:47] Selecting the best feature per precursor...29992 precursors remain.",
			"[19:08:01] Reference target features: 541",
			"[20:07:03] Background: 15689 targets, 13762 decoys",
			"[20:07:03] Reference: 493 targets, 48 decoys",
			"[20:07:04] Training Percolator on the background with seed 1...",
			"[20:07:52] Rescored 541 reference rows (493 targets, 48 decoys) with the background model"};
	private static final int SCORING_LINES = 11;

	private final File folder;
	private final RunSettings settings;
	private final ContextWindow window = new ContextWindow();

	private ContextGuiMock(File folder) {
		this.folder = folder;
		File data = new File("/Users/arianashannon/Documents/Data/50pep_mouse_real_curve");
		this.settings = new RunSettings(RunSettings.Engine.PERCOLATOR, new File(data, RUN + ".dia"),
				new File(data, "IL2_and_IL15_Combo.elib"), new File(data, "mus_musculus_reviewed_uniprot.fasta"),
				new File(data, "context_no_traps/assay.csv"), new File(data, "context_no_traps/results_10perc"), RUN, 0.01f, 1,
				"q2pep", "/Users/arianashannon/context-env/bin/pyisopep", new File(data, "context_no_traps/prediction-cache"), false);
	}

	public static void main(String[] args) throws Exception {
		if (args.length < 1 || args.length > 2) {
			System.err.println("Usage: ContextGuiMock <context_no_traps folder> [image folder]");
			System.exit(1);
		}
		System.setProperty("awt.useSystemAAFontSettings", "on");
		ContextWindow.installLookAndFeel();
		SwingUtilities.invokeAndWait(() -> {
			try {
				ContextGuiMock mock = new ContextGuiMock(new File(args[0]));
				if (args.length == 2) mock.writeImages(new File(args[1]));
				else mock.open();
			} catch (IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
	}

	private void setup() {
		window.showJobs(List.of(), -1);
		window.setLog("Java version: " + System.getProperty("java.version") + "\nContext Graphical Interface (mock)");
		window.showSetup(settings, List.of(new Check("Acquisition", ".dia file, can be read directly", false),
				new Check("Spectral library", ".elib, 29,829 targets with predicted decoys already stored", false),
				new Check("FASTA", "Readable", false),
				new Check("Mass list", "541 scheduled targets (peptide and charge), no duplicate rows", false),
				new Check("pyIsoPEP", "Found, needed for Percolator q-values and PEPs", false),
				new Check("Output folder", "New folder, nothing will be overwritten", false)));
	}

	/** The 3%, 10% and 30% points of the curve, queued as one might run them. */
	private void queue(double fraction, String status) throws IOException {
		window.showJobs(List.of(new Job(RUN.replace("_10perc", "_3perc") + ".dia", "Percolator", 1, passed("_3perc")),
				new Job(RUN + ".dia", "Percolator", fraction, status),
				new Job(RUN.replace("_10perc", "_30perc") + ".dia", "Percolator", 0, "Queued")), 1);
	}

	private String passed(String point) throws IOException {
		String run = RUN.replace("_10perc", point);
		List<ScheduledTarget> targets = ScheduledTarget.read(new File(folder, "assay.csv"),
				new File(folder, "workflows/percolator/" + run + ".peptide.reference.txt"),
				new File(folder, run + "_reference.features.txt.pairs.tsv"), settings.fdr());
		return targets.stream().filter(t -> t.outcome() == ScheduledTarget.Outcome.PASSED).count() + " of " + targets.size()
				+ " passed";
	}

	private void running() throws IOException {
		queue(0.45, "Scoring the acquisition, 45%");
		window.setLog(String.join("\n", List.of(LOG).subList(0, SCORING_LINES)));
		window.showRunning(RunStage.SCORE, 0.45, "45%, working on 550.3 to 552.3 m/z", "3 min 13 s elapsed");
	}

	private void failed() throws IOException {
		queue(0.9, "Failed");
		window.setLog(String.join("\n", LOG) + "\n[20:07:52] ContextPercolatorExecutor failed: Could not start pyIsoPEP [pyisopep]. "
				+ "Install it with `pip install pyIsoPEP` and put it on PATH, or point Context at it with -pyisopep <path>.");
		window.showFailed(RunStage.APPLY, "Context could not start pyIsoPEP.",
				"Choose the pyIsoPEP program under Parameters, then run again. The scored acquisition will be reused.");
	}

	private void finished() throws IOException {
		queue(1, passed("_10perc"));
		File report = new File(folder, "workflows/percolator/" + RUN + ".peptide.reference.txt");
		File pairs = new File(folder, RUN + "_reference.features.txt.pairs.tsv");
		window.showResults(ScheduledTarget.read(new File(folder, "assay.csv"), report, pairs, settings.fdr()), settings,
				"Finished in 8 min 54 s.");
	}

	private void open() {
		JFrame frame = new JFrame("Context (mock, no search is run)");
		frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
		frame.setContentPane(window);
		frame.setJMenuBar(ContextWindow.menuBar());
		ContextLogo.setIcons(frame);
		window.setPreferredSize(SIZE);
		frame.pack();
		frame.setLocationRelativeTo(null);
		setup();
		int[] next = {0};
		RunStage[] stage = {RunStage.LIBRARY};
		Timer replay = new Timer(450, null);
		replay.addActionListener(e -> {
			if (next[0] == LOG.length) {
				replay.stop();
				try {
					finished();
				} catch (IOException error) {
					window.showFailed(RunStage.APPLY, "The mock could not read the finished run.", error.getMessage());
				}
				return;
			}
			String line = LOG[next[0]++];
			window.appendLog(line);
			stage[0] = RunStage.after(stage[0], line);
			boolean percent = line.matches("^\\d+%.*");
			double fraction = percent ? Integer.parseInt(line.substring(0, line.indexOf('%'))) / 100.0 : 0;
			window.showRunning(stage[0], fraction, percent ? line.replace("%\tW", "%, w") : "Working", "Replaying a finished run");
		});
		window.addButton().addActionListener(e -> {
			next[0] = 0;
			stage[0] = RunStage.LIBRARY;
			window.setLog("");
			replay.start();
		});
		window.cancelButton().addActionListener(e -> {
			replay.stop();
			setup();
		});
		frame.setVisible(true);
	}

	private void writeImages(File images) throws IOException {
		if (!images.isDirectory() && !images.mkdirs()) throw new IOException("Could not create " + images);
		setup();
		write(new File(images, "1-setup.png"));
		running();
		write(new File(images, "2-running.png"));
		finished();
		write(new File(images, "3-finished.png"));
		failed();
		write(new File(images, "4-failed.png"));
	}

	private void write(File file) throws IOException {
		JFrame frame = new JFrame();
		frame.setUndecorated(true);
		frame.setContentPane(window);
		frame.setJMenuBar(ContextWindow.menuBar());
		window.setPreferredSize(SIZE);
		frame.pack();
		frame.validate();
		// The console scrolls to its end only once it has a size.
		window.scrollLogToEnd();
		BufferedImage image = new BufferedImage(frame.getRootPane().getWidth() * 2, frame.getRootPane().getHeight() * 2, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		g.scale(2, 2);
		frame.getRootPane().printAll(g);
		g.dispose();
		frame.dispose();
		ImageIO.write(image, "png", file);
	}
}
