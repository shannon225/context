package org.searlelab.context.gui;

import static org.searlelab.context.gui.ContextTheme.*;

import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.WindowConstants;

import org.searlelab.context.gui.JobQueue.Entry;
import org.searlelab.context.gui.JobQueue.State;
import org.searlelab.context.gui.RunPanel.Check;

/**
 * The Context window ({@code java -jar context.jar gui}). It converts .raw files and scores features, one acquisition at a
 * time; confidence estimation is not connected yet.
 */
public final class ContextGui {
	private final ContextWindow window = new ContextWindow();
	private final RawConverter converter = RawConverter.find();
	private final JobQueue queue = new JobQueue(
			new FeatureWorker(converter, line -> SwingUtilities.invokeLater(() -> window.appendLog(line))),
			entry -> SwingUtilities.invokeLater(() -> refresh()));
	private boolean refreshing;

	private ContextGui() {
		window.addButton().addActionListener(e -> add());
		window.cancelButton().addActionListener(e -> {
			int row = window.selectedJob();
			if (row >= 0) queue.cancel(queue.entries().get(row));
		});
		window.onJobSelected(() -> {
			if (!refreshing) refresh();
		});
		window.setLog("Java version: " + System.getProperty("java.version") + "\n"
				+ (converter == null ? "MSForest not found: .raw files cannot be converted." : "MSForest: " + converter.msforest())
				+ "\n");
	}

	public static void main(String[] args) {
		SwingUtilities.invokeLater(() -> {
			try {
				ContextWindow.installLookAndFeel();
			} catch (UnsupportedLookAndFeelException e) {
				throw new IllegalStateException("The window's look and feel could not be installed", e);
			}
			new ContextGui().open();
		});
	}

	private void open() {
		JFrame frame = new JFrame("Context");
		frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
		frame.addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosed(WindowEvent e) {
				queue.cancelAll();
				System.exit(0);
			}
		});
		frame.setContentPane(window);
		frame.setJMenuBar(ContextWindow.menuBar());
		ContextLogo.setIcons(frame);
		window.setPreferredSize(new Dimension(1280, 810));
		frame.pack();
		frame.setLocationRelativeTo(null);
		frame.setVisible(true);
	}

	private void add() {
		RunSettings settings;
		try {
			settings = window.settings();
		} catch (NumberFormatException e) {
			window.showChecks(List.of(new Check("FDR threshold and training seed", "Enter numbers: " + e.getMessage(), true)));
			return;
		}
		List<Check> checks = new ArrayList<>(InputCheck.check(settings, converter));
		if (settings.acquisition() != null && queue.isPending(settings)) {
			checks.add(new Check("Jobs", "This acquisition is already queued or running", true));
		}
		if (checks.stream().anyMatch(Check::problem)) {
			window.showChecks(checks);
			return;
		}
		queue.add(settings);
		window.setCommand(settings.featureArguments(settings.acquisition()));
		refresh();
		if (window.selectedJob() < 0) window.selectJob(queue.entries().size() - 1);
	}

	private void refresh() {
		List<Entry> entries = queue.entries();
		if (entries.isEmpty()) return;
		int selected = window.selectedJob();
		if (selected < 0) selected = entries.size() - 1;
		refreshing = true;
		window.showJobs(entries.stream()
				.map(e -> new Job(name(e.settings.acquisition()), e.settings.engine().label, e.fraction, e.message)).toList(), selected);
		refreshing = false;
		Entry entry = entries.get(selected);
		switch (entry.state) {
		case QUEUED -> window.showWaiting("Queued", "Starts when the job before it ends.");
		case RUNNING -> window.showRunning(entry.stage, entry.fraction, entry.message, "Scoring features");
		case DONE -> window.showScored("Feature files are written beside the acquisition. Confidence estimation is not connected to the window yet.");
		case FAILED -> window.showFailed(entry.stage, entry.message, "Check the console, correct the input and add it again.");
		case CANCELLED -> window.showWaiting("Cancelled", "Add the acquisition again to run it.");
		}
		window.setCancelEnabled(entry.state == State.QUEUED || entry.state == State.RUNNING);
	}

	private static String name(File file) {
		return file.getName();
	}
}
