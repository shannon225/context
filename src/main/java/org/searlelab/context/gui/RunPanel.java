package org.searlelab.context.gui;

import static org.searlelab.context.gui.ContextTheme.*;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;

/** What the selected job shows before it finishes: the input check, its stages, or why it failed. */
final class RunPanel extends JPanel {
	private static final long serialVersionUID = 1L;

	/** One line of the check made before a run. {@code problem} stops the run. */
	record Check(String input, String finding, boolean problem) {
	}

	private final JLabel title = label("", Font.BOLD, 20, BLUE);
	private final JLabel detail = label("", Font.PLAIN, 12, TEXT);
	private final JPanel body = new JPanel(new GridBagLayout());
	private final JProgressBar bar = new JProgressBar(0, 100);

	RunPanel() {
		super(new BorderLayout(0, 12));
		setBackground(SURFACE);
		setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
		JPanel head = new JPanel(new BorderLayout(0, 4));
		head.setOpaque(false);
		head.add(title, BorderLayout.NORTH);
		head.add(detail, BorderLayout.CENTER);
		body.setOpaque(false);
		JPanel top = new JPanel(new BorderLayout(0, 14));
		top.setOpaque(false);
		top.add(head, BorderLayout.NORTH);
		top.add(body, BorderLayout.CENTER);
		add(top, BorderLayout.NORTH);
		bar.setStringPainted(true);
		bar.setPreferredSize(new Dimension(100, 18));
	}

	void showChecks(List<Check> checks) {
		boolean ready = checks.stream().noneMatch(Check::problem);
		heading(ready ? "Ready to add" : "Fix these inputs first", "Press Add Acquisition to start this run.", ready ? BLUE : RED);
		body.removeAll();
		for (int i = 0; i < checks.size(); i++) {
			Check check = checks.get(i);
			line(i, icon(check.problem() ? Glyph.CROSS : Glyph.CHECK, 18, check.problem() ? RED : BLUE), check.input(), check.finding());
		}
		refresh();
	}

	void showRunning(RunStage current, double fraction, String nowDoing, String elapsed) {
		heading("Running", elapsed, BLUE);
		bar.setValue((int) Math.round(fraction * 100));
		bar.setString(nowDoing);
		showStages(current, null);
	}

	/** A heading with no stages, for a job that is waiting or was cancelled. */
	void showWaiting(String state, String note) {
		heading(state, note, BLUE);
		body.removeAll();
		refresh();
	}

	/** The stages up to the split are done; training has not been started. */
	void showScored(String note) {
		heading("Features scored", "<html>" + note + "</html>", BLUE);
		showStages(RunStage.SPLIT, null, true);
	}

	/** Names the stage that failed and why. No confidence result is shown. */
	void showFailed(RunStage stage, String reason, String whatToDo) {
		heading("Run stopped: no confidence result", stage.title + " failed. Files from earlier stages were kept.", RED);
		showStages(stage, "<html><b>" + reason + "</b><br>" + whatToDo + "</html>");
	}

	private void showStages(RunStage current, String failure) {
		showStages(current, failure, false);
	}

	private void showStages(RunStage current, String failure, boolean currentDone) {
		body.removeAll();
		int y = 0;
		for (RunStage stage : RunStage.values()) {
			int order = stage.compareTo(current);
			if (currentDone && order == 0) order = -1;
			boolean broken = failure != null && order == 0;
			line(y++, icon(broken ? Glyph.CROSS : order < 0 ? Glyph.CHECK : order == 0 ? Glyph.WORKING : Glyph.WAITING, 18,
					broken ? RED : order <= 0 ? BLUE : GRAY), stage.title, stage.description);
			if (order != 0) continue;
			JLabel message = label(failure == null ? "" : failure, Font.PLAIN, 12, RED);
			message.setOpaque(true);
			message.setBackground(PALE_RED);
			message.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
			GridBagConstraints c = new GridBagConstraints();
			c.gridx = 1;
			c.gridy = y++;
			c.gridwidth = 2;
			c.fill = GridBagConstraints.HORIZONTAL;
			c.insets = new Insets(6, 0, 2, 0);
			body.add(failure == null ? bar : message, c);
		}
		refresh();
	}

	private void heading(String text, String below, Color color) {
		title.setText(text);
		title.setForeground(color);
		detail.setText(below);
	}

	private void refresh() {
		body.revalidate();
		body.repaint();
	}

	/** Name above, explanation below, so the lines fit the narrow right side. */
	private void line(int y, javax.swing.Icon icon, String name, String text) {
		GridBagConstraints c = new GridBagConstraints();
		c.gridy = y;
		c.anchor = GridBagConstraints.NORTHWEST;
		c.insets = new Insets(y == 0 ? 0 : 8, 0, 0, 10);
		body.add(new JLabel(icon), c);
		JPanel words = new JPanel(new BorderLayout());
		words.setOpaque(false);
		words.add(label(name, Font.BOLD, 13, TEXT), BorderLayout.NORTH);
		words.add(label(text, Font.PLAIN, 12, TEXT), BorderLayout.SOUTH);
		c.weightx = 1;
		c.fill = GridBagConstraints.HORIZONTAL;
		body.add(words, c);
	}
}
