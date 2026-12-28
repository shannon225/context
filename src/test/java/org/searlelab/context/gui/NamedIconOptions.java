package org.searlelab.context.gui;

import static org.searlelab.context.gui.ContextTheme.*;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextLayout;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

import javax.imageio.ImageIO;

/** CTX-022: five versions of icon 2 (target over background) that carry the name. Usage: NamedIconOptions &lt;png&gt; */
public final class NamedIconOptions {
	private static final Color MID_GRAY = new Color(0x8E8E96);
	private static final Color LIGHT_GRAY = new Color(0xC4C4CA);
	private static final String[] NAMES = {"Name below", "Blue name band", "Name on top, in red", "Two-colour name", "On deep blue"};

	private NamedIconOptions() {
	}

	public static void main(String[] args) throws IOException {
		if (args.length == 2 && args[1].equals("borderless")) {
			borderless(new File(args[0]));
			return;
		}
		if (args.length != 1) {
			System.err.println("Usage: NamedIconOptions <output.png> [borderless]");
			System.exit(1);
		}
		int cell = 340;
		BufferedImage sheet = new BufferedImage(cell * 3, 400 * 2, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = sheet.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		for (int i = 0; i < NAMES.length; i++) {
			int x = i % 3 * cell + 42;
			int y = i / 3 * 400 + 24;
			paint(g, i, x, y, 256);
			g.setColor(TEXT);
			g.setFont(new Font("Dialog", Font.BOLD, 22));
			g.drawString((char) ('A' + i) + ". " + NAMES[i], x, y + 294);
			paint(g, i, x, y + 312, 48);
			paint(g, i, x + 64, y + 320, 32);
		}
		g.dispose();
		ImageIO.write(sheet, "png", new File(args[0]));
	}

	/** Version A beside its borderless forms, on light and dark, plus transparent logo files next to the sheet. */
	private static void borderless(File output) throws IOException {
		String[] titles = {"A, as before", "A without the box", "Chromatograms only"};
		Color dark = new Color(0x1C1C22);
		BufferedImage sheet = new BufferedImage(1020, 830, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = sheet.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, 1020, 415);
		g.setColor(dark);
		g.fillRect(0, 415, 1020, 415);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		for (int row = 0; row < 2; row++) {
			for (int column = 0; column < 3; column++) {
				int x = column * 340 + 42;
				int y = row * 415 + 24;
				g.setColor(row == 0 ? TEXT : Color.WHITE);
				g.setFont(new Font("Dialog", Font.BOLD, 22));
				g.drawString(titles[column], x, y + 294);
				for (int[] spot : new int[][] {{x, y, 256}, {x, y + 312, 48}, {x + 64, y + 320, 32}}) {
					if (column == 0) paint(g, 0, spot[0], spot[1], spot[2]);
					else logo(g, spot[0], spot[1], spot[2], column == 1, row == 1);
				}
			}
		}
		g.dispose();
		ImageIO.write(sheet, "png", output);
		for (int i = 0; i < 4; i++) {
			BufferedImage file = new BufferedImage(1024, 1024, BufferedImage.TYPE_INT_ARGB);
			Graphics2D f = file.createGraphics();
			f.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			logo(f, 0, 0, 1024, i < 2, i % 2 == 1);
			f.dispose();
			String name = (i < 2 ? "context-logo" : "context-mark") + (i % 2 == 1 ? "-for-dark" : "") + ".png";
			ImageIO.write(file, "png", new File(output.getParentFile(), name));
		}
	}

	/** Icon 2 with no tile behind it, a little larger to use the freed space. */
	private static void logo(Graphics2D sheet, int x, int y, int size, boolean named, boolean onDark) {
		Graphics2D g = smooth(sheet);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.translate(x, y);
		g.scale(size / 64.0, size / 64.0);
		g.translate(32, 32);
		g.scale(1.1, 1.1);
		g.translate(-32, named ? -32.5 : -26);
		Color ink = onDark ? Color.WHITE : BLUE;
		peaks(g, 43, 0.8, ink, onDark ? new Color(0xC2233C) : RED);
		if (named) name(g, 57, 13, "Context", ink, null);
		g.dispose();
	}

	private static void paint(Graphics2D sheet, int version, int x, int y, int size) {
		Graphics2D g = smooth(sheet);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.translate(x, y);
		g.scale(size / 64.0, size / 64.0);
		g.setColor(version == 4 ? BLUE : Color.WHITE);
		g.fill(new RoundRectangle2D.Double(0, 0, 64, 64, 14, 14));
		if (version == 1) {
			Graphics2D band = (Graphics2D) g.create();
			band.clip(new RoundRectangle2D.Double(0, 0, 64, 64, 14, 14));
			band.setColor(BLUE);
			band.fillRect(0, 46, 64, 18);
			band.dispose();
		}
		if (version != 4) {
			g.setColor(BLUE);
			g.setStroke(new BasicStroke(2));
			g.draw(new RoundRectangle2D.Double(1, 1, 62, 62, 13, 13));
		}
		switch (version) {
		case 0 -> {
			peaks(g, 43, 0.8, BLUE, RED);
			name(g, 57, 13, "Context", BLUE, null);
		}
		case 1 -> {
			peaks(g, 44, 0.86, BLUE, RED);
			name(g, 59, 13, "Context", Color.WHITE, null);
		}
		case 2 -> {
			name(g, 16, 13, "Context", RED, null);
			peaks(g, 55, 0.8, BLUE, RED);
		}
		case 3 -> {
			peaks(g, 43, 0.8, MID_GRAY, RED);
			name(g, 57, 13, "Context", BLUE, "text");
		}
		default -> {
			peaks(g, 43, 0.8, Color.WHITE, new Color(0xC2233C));
			name(g, 57, 13, "Context", Color.WHITE, null);
		}
		}
		g.dispose();
	}

	/** Seven gray background peaks and the red target, standing on a baseline. {@code height} scales them. */
	private static void peaks(Graphics2D g, double base, double height, Color baseline, Color target) {
		double[][] background = {{19, 36}, {46, 30}, {37, 20}, {14, 22}, {50, 17}, {41, 34}, {25, 13}};
		for (int i = 0; i < background.length; i++) {
			stroke(g, i < 3 ? LIGHT_GRAY : MID_GRAY, 1.9f);
			g.draw(bell(32 + (background[i][0] - 32) * 0.78, base, background[i][1] * height));
		}
		stroke(g, target, 3.2f);
		g.draw(bell(32 + (30 - 32) * 0.78, base, 44 * height));
		stroke(g, baseline, 2.2f);
		g.draw(new Line2D.Double(7, base + 1, 57, base + 1));
	}

	private static Path2D bell(double x, double base, double height) {
		Path2D path = new Path2D.Double();
		path.moveTo(x - 13, base);
		path.curveTo(x - 5.4, base, x - 5.4, base - height, x, base - height);
		path.curveTo(x + 5.4, base - height, x + 5.4, base, x + 13, base);
		return path;
	}

	/** Centred on the tile; {@code redEnding}, if given, is the last part of the name, drawn in red. */
	private static void name(Graphics2D g, double base, int size, String name, Color color, String redEnding) {
		Font font = new Font("Arial", Font.BOLD, size);
		if (!font.getFamily().equals("Arial")) font = new Font("Liberation Sans", Font.BOLD, size);
		float left = (float) (32 - new TextLayout(name, font, g.getFontRenderContext()).getAdvance() / 2);
		g.setFont(font);
		g.setColor(color);
		g.drawString(name, left, (float) base);
		if (redEnding != null) {
			String start = name.substring(0, name.length() - redEnding.length());
			g.setColor(RED);
			g.drawString(redEnding, left + new TextLayout(start, font, g.getFontRenderContext()).getAdvance(), (float) base);
		}
	}

	private static void stroke(Graphics2D g, Color color, float width) {
		g.setColor(color);
		g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	}
}
