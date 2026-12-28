package org.searlelab.context.gui;

import static org.searlelab.context.gui.ContextTheme.*;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;

import org.searlelab.context.gui.ScheduledTarget.Outcome;

/** The right column after a run: how many scheduled targets passed, and what happened to each one. */
final class ResultsPanel extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final Map<Outcome, Color> COLORS = new EnumMap<>(Map.of(Outcome.PASSED, BLUE, Outcome.ABOVE_THRESHOLD,
			RED, Outcome.LOST_TO_DECOY, GRAY, Outcome.NOT_SCORED, MID_BLUE));

	private final JLabel headline = label("", Font.BOLD, 20, BLUE);
	private final JLabel detail = label("", Font.PLAIN, 12, TEXT);
	private final CountBar counts = new CountBar();
	private final JPanel legend = plain(new FlowLayout(FlowLayout.LEFT, 0, 0));
	private final Model model = new Model();
	private final TableRowSorter<Model> sorter = new TableRowSorter<>(model);
	private final JComboBox<String> show = new JComboBox<>(new String[] {"All results", "Passed", "Above threshold", "Lost to decoy", "Not scored"});
	private final JTextField search = new JTextField();

	ResultsPanel() {
		super(new BorderLayout(0, 8));
		setBackground(SURFACE);
		setBorder(BorderFactory.createEmptyBorder(8, 10, 10, 10));

		JPanel head = plain(new BorderLayout(0, 2));
		head.add(headline, BorderLayout.NORTH);
		head.add(detail, BorderLayout.CENTER);

		JPanel summary = plain(new BorderLayout(0, 6));
		summary.add(counts, BorderLayout.NORTH);
		summary.add(legend, BorderLayout.CENTER);

		JTable table = new JTable(model);
		table.setRowSorter(sorter);
		table.setFont(font(Font.PLAIN, 13));
		table.setRowHeight(23);
		table.setShowGrid(false);
		table.setShowHorizontalLines(true);
		table.setGridColor(new Color(0xE9EEF3));
		table.setIntercellSpacing(new Dimension(0, 1));
		table.setSelectionBackground(MID_BLUE);
		table.setSelectionForeground(TEXT);
		table.setFillsViewportHeight(true);
		table.setBackground(SURFACE);
		table.setDefaultRenderer(Object.class, new Cell());
		table.setDefaultRenderer(Double.class, new Cell());
		table.setDefaultRenderer(Byte.class, new Cell());
		table.getTableHeader().setReorderingAllowed(false);
		int[] widths = {170, 22, 98, 46, 52, 60, 58, 150};
		for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
		JScrollPane scroll = new JScrollPane(table);
		scroll.setBorder(BorderFactory.createLineBorder(MID_BLUE));
		scroll.getViewport().setBackground(SURFACE);

		show.addActionListener(e -> filter());
		show.setPreferredSize(new Dimension(150, 26));
		search.setPreferredSize(new Dimension(170, 26));
		search.getDocument().addDocumentListener(new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent e) {
				filter();
			}

			@Override
			public void removeUpdate(DocumentEvent e) {
				filter();
			}

			@Override
			public void changedUpdate(DocumentEvent e) {
				filter();
			}
		});
		JPanel filters = plain(new FlowLayout(FlowLayout.LEFT, 0, 0));
		filters.add(label("Show  ", Font.PLAIN, 13, TEXT));
		filters.add(show);
		filters.add(label("     Find peptide or protein  ", Font.PLAIN, 13, TEXT));
		filters.add(search);
		JPanel targets = plain(new BorderLayout(0, 10));
		targets.add(filters, BorderLayout.NORTH);
		targets.add(scroll, BorderLayout.CENTER);

		JPanel top = plain(new BorderLayout(0, 8));
		top.add(head, BorderLayout.NORTH);
		top.add(summary, BorderLayout.CENTER);
		add(top, BorderLayout.NORTH);
		add(targets, BorderLayout.CENTER);
	}

	void show(List<ScheduledTarget> targets, RunSettings settings, String elapsed) {
		Map<Outcome, Integer> tally = new EnumMap<>(Outcome.class);
		for (Outcome outcome : Outcome.values()) tally.put(outcome, 0);
		for (ScheduledTarget target : targets) tally.merge(target.outcome(), 1, Integer::sum);
		long byPEP = targets.stream().filter(t -> t.pep() != null && t.pep() <= settings.fdr()).count();

		headline.setText(tally.get(Outcome.PASSED) + " of " + targets.size() + " scheduled targets passed");
		detail.setText(settings.engine().label + ", q-value \u2264 " + settings.fdr() + ". At PEP \u2264 " + settings.fdr() + ", " + byPEP
				+ " would pass. " + elapsed);
		counts.tally = tally;
		legend.removeAll();
		tally.forEach((outcome, count) -> {
			JLabel entry = label(outcome.label + "  " + count, Font.PLAIN, 13, TEXT);
			entry.setIcon(dot(COLORS.get(outcome)));
			entry.setIconTextGap(7);
			entry.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 26));
			legend.add(entry);
		});
		model.targets = targets;
		model.fireTableDataChanged();
	}

	private void filter() {
		String wanted = (String) show.getSelectedItem();
		String text = search.getText().trim().toLowerCase(Locale.ROOT);
		sorter.setRowFilter(new RowFilter<Model, Integer>() {
			@Override
			public boolean include(Entry<? extends Model, ? extends Integer> entry) {
				ScheduledTarget target = model.targets.get(entry.getIdentifier());
				return (show.getSelectedIndex() == 0 || target.outcome().label.equals(wanted))
						&& (target.peptide() + " " + target.protein()).toLowerCase(Locale.ROOT).contains(text);
			}
		});
	}

	private static javax.swing.Icon dot(Color color) {
		return new javax.swing.Icon() {
			@Override
			public void paintIcon(Component c, Graphics graphics, int x, int y) {
				Graphics2D g = smooth(graphics);
				g.setColor(color);
				g.fillOval(x, y, 10, 10);
				g.dispose();
			}

			@Override
			public int getIconWidth() {
				return 10;
			}

			@Override
			public int getIconHeight() {
				return 10;
			}
		};
	}

	private static final class CountBar extends JComponent {
		private static final long serialVersionUID = 1L;
		private Map<Outcome, Integer> tally = Map.of();

		CountBar() {
			setPreferredSize(new Dimension(100, 16));
		}

		@Override
		protected void paintComponent(Graphics graphics) {
			Graphics2D g = smooth(graphics);
			g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 8, 8));
			double total = tally.values().stream().mapToInt(Integer::intValue).sum();
			double x = 0;
			for (Map.Entry<Outcome, Integer> part : tally.entrySet()) {
				double width = getWidth() * part.getValue() / total;
				g.setColor(COLORS.get(part.getKey()));
				g.fill(new java.awt.geom.Rectangle2D.Double(x, 0, Math.max(0, width - 2), getHeight()));
				x += width;
			}
			g.dispose();
		}
	}

	private static final class Model extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		private static final String[] COLUMNS = {"Peptide", "z", "Protein", "RT", "Score", "q-value", "PEP", "Result"};
		private transient List<ScheduledTarget> targets = List.of();

		@Override
		public int getRowCount() {
			return targets.size();
		}

		@Override
		public int getColumnCount() {
			return COLUMNS.length;
		}

		@Override
		public String getColumnName(int column) {
			return COLUMNS[column];
		}

		@Override
		public Class<?> getColumnClass(int column) {
			return switch (column) {
			case 1 -> Byte.class;
			case 3, 4, 5, 6 -> Double.class;
			case 7 -> Outcome.class;
			default -> String.class;
			};
		}

		@Override
		public Object getValueAt(int row, int column) {
			ScheduledTarget target = targets.get(row);
			return switch (column) {
			case 0 -> target.peptide();
			case 1 -> target.charge();
			case 2 -> target.protein();
			case 3 -> target.rtMinutes();
			case 4 -> target.score();
			case 5 -> target.qValue();
			case 6 -> target.pep();
			default -> target.outcome();
			};
		}
	}

	/** Rounds for display only. Sorting and pass or fail use the full-precision values. */
	private static final class Cell extends DefaultTableCellRenderer {
		private static final long serialVersionUID = 1L;

		@Override
		public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focused, int row, int column) {
			String text = value == null ? "\u2013" : value.toString();
			if (value instanceof Double number) {
				text = column == 3 ? String.format(Locale.ROOT, "%.1f", number) : column == 4 ? String.format(Locale.ROOT, "%.2f", number)
						: number < 0.0001 ? String.format(Locale.ROOT, "%.1e", number) : String.format(Locale.ROOT, "%.4f", number);
			}
			if (column == 0) text = text.replaceAll("\\[([+-]\\d+\\.\\d{2})\\d*\\]", "[$1]");
			if (column == 2) text = text.isEmpty() ? "\u2013" : text.replaceAll("[a-z]{2}\\|[^|]+\\|", "");
			super.getTableCellRendererComponent(table, text, selected, false, row, column);
			setBorder(BorderFactory.createEmptyBorder(0, 10, 0, column == 7 ? 4 : 8));
			setHorizontalAlignment(column == 1 || column >= 3 && column <= 6 ? SwingConstants.RIGHT : SwingConstants.LEFT);
			setForeground(TEXT);
			setIcon(null);
			setToolTipText(value == null ? null : value.toString());
			if (value instanceof Outcome outcome) {
				setText(outcome.label);
				setIcon(dot(COLORS.get(outcome)));
				setIconTextGap(7);
			}
			return this;
		}
	}

	private static JPanel plain(java.awt.LayoutManager layout) {
		JPanel panel = new JPanel(layout);
		panel.setOpaque(false);
		panel.setAlignmentX(Component.LEFT_ALIGNMENT);
		return panel;
	}
}
