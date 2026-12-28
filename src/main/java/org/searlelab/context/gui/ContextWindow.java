package org.searlelab.context.gui;

import static org.searlelab.context.gui.ContextTheme.*;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.table.DefaultTableModel;

/**
 * The Context window, arranged as EncyclopeDIA's: menu bar, parameter tabs above a console on the left, the job queue on
 * the right with the selected job's stages or results under it, and a status bar.
 */
public final class ContextWindow extends JPanel {
	private static final long serialVersionUID = 1L;

	private final SetupPanel setup = new SetupPanel();
	private final RunPanel run = new RunPanel();
	private final ResultsPanel results = new ResultsPanel();
	private final CardLayout cards = new CardLayout();
	private final JPanel detail = new JPanel(cards);
	private final JTextPane console = new JTextPane();
	private final JButton add = new JButton("Add Acquisition", icon(Glyph.ACQUISITION, 18, BLUE));
	private final JButton cancel = new JButton("Cancel Job", icon(Glyph.CROSS, 16, RED));
	private final JButton openFolder = new JButton("Open Output Folder", icon(Glyph.FOLDER, 18, BLUE));
	private final DefaultTableModel jobs = new DefaultTableModel(new String[] {"File", "Type", "Progress"}, 0) {
		private static final long serialVersionUID = 1L;

		@Override
		public boolean isCellEditable(int row, int column) {
			return false;
		}
	};
	private final JTable jobTable = new JTable(jobs);
	private String command = "";

	/** Call once, before the first window is built. */
	public static void installLookAndFeel() throws UnsupportedLookAndFeelException {
		ContextTheme.install();
	}

	public ContextWindow() {
		super(new BorderLayout());

		console.setEditable(false);
		console.setFont(font(Font.PLAIN, 11));
		JScrollPane log = new JScrollPane(console);
		log.setColumnHeaderView(label(" Console:", Font.BOLD, 12, RED));
		JSplitPane left = new JSplitPane(JSplitPane.VERTICAL_SPLIT, setup, log);
		left.setResizeWeight(1);
		left.setDividerSize(6);
		left.setDividerLocation(544);
		left.setMinimumSize(new Dimension(500, 100));
		left.setPreferredSize(new Dimension(500, 100));

		JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
		toolbar.add(label("Jobs:", Font.BOLD, 15, BLUE));
		toolbar.add(add);
		toolbar.add(cancel);
		toolbar.add(openFolder);
		JButton copy = new JButton("Copy Command");
		copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(command), null));
		toolbar.add(copy);

		jobTable.setRowHeight(22);
		jobTable.setFillsViewportHeight(true);
		jobTable.setSelectionBackground(PALE_BLUE);
		jobTable.setSelectionForeground(TEXT);
		jobTable.getColumnModel().getColumn(0).setPreferredWidth(430);
		jobTable.getColumnModel().getColumn(1).setPreferredWidth(80);
		jobTable.getColumnModel().getColumn(2).setPreferredWidth(240);
		jobTable.getColumnModel().getColumn(2).setCellRenderer(ContextWindow::progress);
		JScrollPane queue = new JScrollPane(jobTable);
		queue.setPreferredSize(new Dimension(100, 92));

		detail.add(run, "run");
		detail.add(results, "results");
		JPanel top = new JPanel(new BorderLayout());
		top.add(toolbar, BorderLayout.NORTH);
		top.add(queue, BorderLayout.CENTER);
		JPanel right = new JPanel(new BorderLayout(0, 6));
		right.add(top, BorderLayout.NORTH);
		right.add(detail, BorderLayout.CENTER);

		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
		split.setDividerSize(10);

		JPanel status = new JPanel(new BorderLayout());
		status.setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 4));
		status.add(label("Context: confidence estimation for targeted proteomics", Font.PLAIN, 11, TEXT), BorderLayout.WEST);
		Runtime memory = Runtime.getRuntime();
		status.add(label((memory.totalMemory() - memory.freeMemory()) / 1_000_000 + " of " + memory.maxMemory() / 1_000_000
				+ " MB used", Font.PLAIN, 11, TEXT), BorderLayout.EAST);

		add(split, BorderLayout.CENTER);
		add(status, BorderLayout.SOUTH);
	}

	public static JMenuBar menuBar() {
		JMenuBar bar = new JMenuBar();
		String[][] menus = {{"File", "Open parameters...", "Save parameters...", "Quit"}, {"View", "Console", "Results folder"},
				{"Help", "Documentation", "About Context"}};
		for (String[] names : menus) {
			JMenu menu = new JMenu(names[0]);
			for (int i = 1; i < names.length; i++) menu.add(new JMenuItem(names[i]));
			bar.add(menu);
		}
		return bar;
	}

	private static Component progress(JTable table, Object value, boolean selected, boolean focused, int row, int column) {
		Job job = (Job) value;
		JProgressBar bar = new JProgressBar(0, 100);
		bar.setValue((int) Math.round(job.fraction() * 100));
		bar.setString(job.status());
		bar.setStringPainted(true);
		return bar;
	}

	/** Replaces the queue and highlights the job whose details are showing. */
	public void showJobs(List<Job> queue, int selected) {
		jobs.setRowCount(0);
		for (Job job : queue) jobs.addRow(new Object[] {job.file(), job.type(), job});
		if (selected >= 0) jobTable.setRowSelectionInterval(selected, selected);
	}

	public void showSetup(RunSettings settings, List<RunPanel.Check> checks) {
		setup.show(settings);
		command = commandLine(settings.toArguments());
		add.setEnabled(checks.stream().noneMatch(RunPanel.Check::problem));
		cancel.setEnabled(false);
		openFolder.setEnabled(false);
		run.showChecks(checks);
		cards.show(detail, "run");
	}

	public void showRunning(RunStage stage, double fraction, String nowDoing, String elapsed) {
		cancel.setEnabled(true);
		openFolder.setEnabled(true);
		run.showRunning(stage, fraction, nowDoing, elapsed);
		cards.show(detail, "run");
	}

	public void showFailed(RunStage stage, String reason, String whatToDo) {
		cancel.setEnabled(false);
		openFolder.setEnabled(true);
		run.showFailed(stage, reason, whatToDo);
		cards.show(detail, "run");
	}

	public void showResults(List<ScheduledTarget> targets, RunSettings settings, String elapsed) {
		cancel.setEnabled(false);
		openFolder.setEnabled(true);
		results.show(targets, settings, elapsed);
		cards.show(detail, "results");
	}

	public void showChecks(List<RunPanel.Check> checks) {
		run.showChecks(checks);
		cards.show(detail, "run");
	}

	public void showWaiting(String state, String note) {
		openFolder.setEnabled(false);
		run.showWaiting(state, note);
		cards.show(detail, "run");
	}

	public void showScored(String note) {
		run.showScored(note);
		cards.show(detail, "run");
	}

	RunSettings settings() {
		return setup.settings();
	}

	void setCommand(List<String> arguments) {
		command = commandLine(arguments);
	}

	int selectedJob() {
		return jobTable.getSelectedRow();
	}

	void selectJob(int row) {
		jobTable.setRowSelectionInterval(row, row);
	}

	void onJobSelected(Runnable action) {
		jobTable.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && jobTable.getSelectedRow() >= 0) action.run();
		});
	}

	void setCancelEnabled(boolean enabled) {
		cancel.setEnabled(enabled);
	}

	/** The command name, then its arguments; any with spaces are quoted. */
	static String commandLine(List<String> arguments) {
		StringBuilder text = new StringBuilder("java -jar context.jar ").append(arguments.get(0));
		for (String value : arguments.subList(1, arguments.size())) {
			text.append(' ').append(value.contains(" ") ? '"' + value + '"' : value);
		}
		return text.toString();
	}

	public void setLog(String text) {
		console.setText(text);
		console.setCaretPosition(console.getDocument().getLength());
	}

	public void appendLog(String line) {
		setLog(console.getText() + line + "\n");
	}

	public void scrollLogToEnd() {
		console.scrollRectToVisible(new java.awt.Rectangle(0, console.getPreferredSize().height - 1, 1, 1));
	}

	public JButton addButton() {
		return add;
	}

	public JButton cancelButton() {
		return cancel;
	}
}
