package org.searlelab.context.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.List;

import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.metal.MetalLookAndFeel;
import javax.swing.plaf.metal.OceanTheme;

/** EncyclopeDIA's look (Java's Metal look and feel) recolored in Context's dark red and deep blue. No dependencies. */
final class ContextTheme {
	static final Color RED = new Color(0x7E1122);
	static final Color BLUE = new Color(0x14306E);
	static final Color PALE_RED = new Color(0xF2D5D9);
	static final Color PALE_BLUE = new Color(0xDCE3F4);
	static final Color MID_BLUE = new Color(0x8FA0CC);
	static final Color GRAY = new Color(0x9A9AA2);
	static final Color OPTIONAL = new Color(0xDEDEE3);
	static final Color TEXT = new Color(0x1C1C22);
	static final Color SURFACE = Color.WHITE;

	private ContextTheme() {
	}

	static void install() throws UnsupportedLookAndFeelException {
		MetalLookAndFeel.setCurrentTheme(new OceanTheme() {
			@Override
			protected ColorUIResource getPrimary1() {
				return new ColorUIResource(BLUE);
			}

			@Override
			protected ColorUIResource getPrimary2() {
				return new ColorUIResource(MID_BLUE);
			}

			@Override
			protected ColorUIResource getPrimary3() {
				return new ColorUIResource(PALE_BLUE);
			}

			@Override
			protected ColorUIResource getSecondary1() {
				return new ColorUIResource(0x6E7799);
			}
		});
		UIManager.setLookAndFeel(new MetalLookAndFeel());
		UIManager.put("swing.boldMetal", Boolean.FALSE);
		List<Object> gradient = List.of(0.3f, 0f, new ColorUIResource(PALE_BLUE), new ColorUIResource(Color.WHITE),
				new ColorUIResource(0xB9C5E4));
		UIManager.put("Button.gradient", gradient);
		UIManager.put("ScrollBar.gradient", gradient);
		UIManager.put("RadioButton.gradient", gradient);
		UIManager.put("CheckBox.gradient", gradient);
		UIManager.put("ProgressBar.foreground", new ColorUIResource(BLUE));
		UIManager.put("ProgressBar.selectionBackground", new ColorUIResource(BLUE));
		UIManager.put("ProgressBar.selectionForeground", new ColorUIResource(Color.WHITE));
		UIManager.put("TabbedPane.selected", new ColorUIResource(PALE_BLUE));
		UIManager.put("TabbedPane.contentAreaColor", new ColorUIResource(PALE_BLUE));
	}

	static Font font(int style, float size) {
		return new Font("Dialog", style, Math.round(size));
	}

	static JLabel label(String text, int style, float size, Color color) {
		JLabel label = new JLabel(text);
		label.setFont(font(style, size));
		label.setForeground(color);
		label.setAlignmentX(Component.LEFT_ALIGNMENT);
		return label;
	}

	static Graphics2D smooth(Graphics graphics) {
		Graphics2D g = (Graphics2D) graphics.create();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		return g;
	}

	/** Original Context glyphs, drawn on a 16 x 16 grid so they stay sharp at every display scale. */
	enum Glyph {
		ACQUISITION, LIBRARY, FASTA, MASS_LIST, FOLDER, CHECK, CROSS, WAITING, WORKING, CHEVRON
	}

	static Icon icon(Glyph glyph, int size, Color color) {
		return new Icon() {
			@Override
			public void paintIcon(Component c, Graphics graphics, int x, int y) {
				Graphics2D g = smooth(graphics);
				g.translate(x, y);
				g.scale(size / 16.0, size / 16.0);
				g.setColor(color);
				g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				draw(glyph, g, color);
				g.dispose();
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

	private static void draw(Glyph glyph, Graphics2D g, Color color) {
		switch (glyph) {
		case ACQUISITION -> path(g, 1.5, 13, 4.5, 13, 6, 9.5, 7.2, 13, 8.2, 13, 10, 2.5, 11.8, 13, 14.5, 13);
		case LIBRARY -> {
			path(g, 1.5, 13.5, 14.5, 13.5);
			line(g, 3.5, 13, 3.5, 7);
			line(g, 6.5, 13, 6.5, 3);
			line(g, 9.5, 13, 9.5, 8.5);
			line(g, 12.5, 13, 12.5, 5);
		}
		case FASTA -> {
			path(g, 2, 2.5, 4.5, 4.2, 2, 6);
			line(g, 7, 4.2, 14, 4.2);
			line(g, 2, 9, 14, 9);
			line(g, 2, 13, 10, 13);
		}
		case MASS_LIST -> {
			g.draw(new RoundRectangle2D.Double(1.8, 2.2, 12.4, 11.6, 2, 2));
			line(g, 1.8, 6, 14.2, 6);
			line(g, 1.8, 9.9, 14.2, 9.9);
			line(g, 6.4, 2.2, 6.4, 13.8);
		}
		case FOLDER -> path(g, 1.5, 13, 1.5, 3.2, 6, 3.2, 7.6, 5, 14.5, 5, 14.5, 13, 1.5, 13);
		case CHECK -> {
			g.fillOval(0, 0, 16, 16);
			g.setColor(Color.WHITE);
			g.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			path(g, 4.6, 8.3, 7, 10.7, 11.5, 5.7);
		}
		case CROSS -> {
			g.fillOval(0, 0, 16, 16);
			g.setColor(Color.WHITE);
			g.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			line(g, 5.4, 5.4, 10.6, 10.6);
			line(g, 10.6, 5.4, 5.4, 10.6);
		}
		case WAITING -> g.drawOval(1, 1, 14, 14);
		case WORKING -> {
			g.drawOval(1, 1, 14, 14);
			g.fillOval(5, 5, 6, 6);
		}
		case CHEVRON -> path(g, 3.5, 6, 8, 10.5, 12.5, 6);
		}
	}

	private static void line(Graphics2D g, double x1, double y1, double x2, double y2) {
		path(g, x1, y1, x2, y2);
	}

	private static void path(Graphics2D g, double... points) {
		Path2D path = new Path2D.Double();
		path.moveTo(points[0], points[1]);
		for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
		g.draw(path);
	}
}
