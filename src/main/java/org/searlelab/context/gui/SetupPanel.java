package org.searlelab.context.gui;

import static org.searlelab.context.gui.ContextTheme.*;

import java.awt.Graphics;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.File;

import javax.swing.Icon;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;

/**
 * The parameter tabs, laid out as EncyclopeDIA's: a tab for each mode, a description, then the parameters. Settings stay
 * editable while jobs run, because each job keeps a copy of the settings it was added with.
 */
final class SetupPanel extends JPanel {
	private static final long serialVersionUID = 1L;

	private final JTabbedPane tabs = new JTabbedPane();
	private final JPanel[] pages = {new JPanel(new BorderLayout()), new JPanel(new BorderLayout())};
	private final JPanel form = new JPanel();
	private final JLabel mode = label("", Font.BOLD, 22, RED);
	private final JTextArea about = new JTextArea(3, 20);
	private final FileRow acquisition = new FileRow("Acquisition", true);
	private final FileRow library = new FileRow("Spectral library", true);
	private final FileRow fasta = new FileRow("FASTA", true);
	private final FileRow massList = new FileRow("Mass list", true);
	private final FileRow output = new FileRow("Output folder", true);
	private final FileRow predictionStore = new FileRow("Stored predictions", false);
	private final FileRow pyIsoPEP = new FileRow("pyIsoPEP program", false);
	private final JTextField prefix = new JTextField();
	private final JTextField fdr = new JTextField("0.01");
	private final JTextField seed = new JTextField("1");
	private final JComboBox<String> pepMethod = new JComboBox<>(new String[] {"q2pep", "d2pep"});
	private final JCheckBox clearLock = new JCheckBox("Clear a lock left by an interrupted run");

	SetupPanel() {
		super(new BorderLayout());
		form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
		form.setBackground(SURFACE);
		form.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

		JPanel head = plain(new BorderLayout(10, 0));
		head.add(new JLabel(logo(96, true)), BorderLayout.WEST);
		JPanel words = plain(new BorderLayout(0, 4));
		words.add(mode, BorderLayout.NORTH);
		about.setLineWrap(true);
		about.setWrapStyleWord(true);
		about.setEditable(false);
		about.setOpaque(false);
		about.setFont(font(Font.PLAIN, 12));
		words.add(about, BorderLayout.CENTER);
		head.add(words, BorderLayout.CENTER);
		add(form, head, 8);
		add(form, label("Parameters:", Font.BOLD, 15, BLUE), 2);
		for (FileRow row : new FileRow[] {acquisition, library, fasta, massList, output}) add(form, row, 3);
		add(form, row("Run name:", prefix), 3);
		JPanel numbers = plain(new GridLayout(1, 2, 8, 0));
		numbers.add(row("FDR threshold:", fdr));
		numbers.add(row("Training seed:", seed));
		add(form, numbers, 3);
		add(form, row("PEP method:", pepMethod), 3);
		add(form, pyIsoPEP, 3);
		add(form, predictionStore, 3);
		clearLock.setOpaque(false);
		add(form, clearLock, 0);

		tabs.addTab("Percolator", logo(20, false), pages[0]);
		tabs.addTab("mProphet", logo(20, false), pages[1]);
		tabs.addChangeListener(e -> updateMode());
		add(tabs, BorderLayout.CENTER);
		updateMode();
	}

	private static Icon logo(int size, boolean named) {
		return new Icon() {
			@Override
			public void paintIcon(Component c, Graphics g, int x, int y) {
				ContextLogo.paint(g, x, y, size, named);
			}

			@Override
			public int getIconWidth() {
				return size;
			}

			@Override
			public int getIconHeight() {
				return size;
			}
		};
	}

	private void updateMode() {
		boolean percolator = tabs.getSelectedIndex() == 0;
		pages[tabs.getSelectedIndex()].add(form, BorderLayout.NORTH);
		pages[tabs.getSelectedIndex()].setBackground(SURFACE);
		mode.setText(percolator ? "Percolator Mode" : "mProphet Mode");
		about.setText(percolator
				? "Trains Percolator on the background peptides in your PRM run, then applies that model to your scheduled "
						+ "peptides. q-values and PEPs come from pyIsoPEP."
				: "Trains an mProphet LDA on the background peptides in your PRM run, then applies that model to your "
						+ "scheduled peptides. q-values: Benjamini-Hochberg. PEPs: Storey's method.");
		pepMethod.setEnabled(percolator);
		pyIsoPEP.setEnabled(percolator);
	}

	void show(RunSettings settings) {
		tabs.setSelectedIndex(settings.engine() == RunSettings.Engine.PERCOLATOR ? 0 : 1);
		acquisition.set(settings.acquisition());
		library.set(settings.library());
		fasta.set(settings.fasta());
		massList.set(settings.massList());
		output.set(settings.outputDirectory());
		predictionStore.set(settings.predictionStore());
		prefix.setText(settings.prefix());
		prefix.setCaretPosition(0);
		fdr.setText(Float.toString(settings.fdr()));
		seed.setText(Integer.toString(settings.seed()));
		pepMethod.setSelectedItem(settings.pepMethod());
		pyIsoPEP.set(settings.pyIsoPEP().isBlank() ? null : new File(settings.pyIsoPEP()));
		clearLock.setSelected(settings.clearStaleStoreLock());
	}

	RunSettings settings() {
		return new RunSettings(tabs.getSelectedIndex() == 0 ? RunSettings.Engine.PERCOLATOR : RunSettings.Engine.MPROPHET,
				acquisition.file, library.file, fasta.file, massList.file, output.file, prefix.getText().trim(),
				Float.parseFloat(fdr.getText().trim()), Integer.parseInt(seed.getText().trim()),
				(String) pepMethod.getSelectedItem(), pyIsoPEP.file == null ? "" : pyIsoPEP.file.getPath(), predictionStore.file,
				clearLock.isSelected());
	}

	private static void add(JPanel form, javax.swing.JComponent component, int gap) {
		component.setAlignmentX(Component.LEFT_ALIGNMENT);
		component.setMaximumSize(new Dimension(Integer.MAX_VALUE, component.getPreferredSize().height));
		form.add(component);
		form.add(Box.createVerticalStrut(gap));
	}

	private static JPanel plain(java.awt.LayoutManager layout) {
		JPanel panel = new JPanel(layout);
		panel.setOpaque(false);
		return panel;
	}

	private static JPanel row(String name, javax.swing.JComponent value) {
		JPanel row = plain(new BorderLayout(4, 0));
		row.add(label(name, Font.BOLD, 12, TEXT), BorderLayout.WEST);
		row.add(value, BorderLayout.CENTER);
		return row;
	}

	/**
	 * EncyclopeDIA's file row: a filled band with the name, the chosen file and an Edit button. A required file that is
	 * missing is tinted red.
	 */
	private static final class FileRow extends JPanel {
		private static final long serialVersionUID = 1L;
		private final boolean required;
		private final JPanel band = new JPanel(new BorderLayout(6, 0));
		private final JLabel chosen = label("", Font.PLAIN, 12, TEXT);
		private final JButton edit = new JButton("Edit");
		private File file;

		FileRow(String name, boolean required) {
			super(new BorderLayout());
			this.required = required;
			band.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(MID_BLUE),
					BorderFactory.createEmptyBorder(3, 4, 3, 4)));
			band.add(label(name + (required ? " (required):" : " (optional):"), Font.BOLD, 12, TEXT), BorderLayout.WEST);
			chosen.setPreferredSize(new Dimension(20, 16));
			band.add(chosen, BorderLayout.CENTER);
			edit.addActionListener(e -> {
				JFileChooser chooser = new JFileChooser(file);
				chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
				if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) set(chooser.getSelectedFile());
			});
			add(band, BorderLayout.CENTER);
			add(edit, BorderLayout.EAST);
			set(null);
		}

		void set(File file) {
			this.file = file;
			// Keep both ends of a long name: runs often differ only near the end.
			String text = file == null ? "Please select file..." : file.getName();
			chosen.setText(text.length() <= 34 ? text : text.substring(0, 8) + "\u2026" + text.substring(text.length() - 24));
			chosen.setToolTipText(file == null ? null : file.getPath());
			Color fill = file != null ? PALE_BLUE : required ? PALE_RED : OPTIONAL;
			band.setBackground(fill);
		}

		@Override
		public void setEnabled(boolean enabled) {
			super.setEnabled(enabled);
			edit.setEnabled(enabled);
			chosen.setEnabled(enabled);
		}
	}
}
