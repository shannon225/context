package org.searlelab.context.gui;

import static org.searlelab.context.gui.ContextTheme.*;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

import javax.imageio.ImageIO;

/** CTX-022: ten candidate icons for Context on one sheet, each at 256, 48, 32 and 16 px. Usage: IconOptions &lt;png&gt; [option numbers] */
public final class IconOptions {
	private static final Color LIGHT_BLUE = new Color(0x9DAEDB);
	private static final Color LIGHT_RED = new Color(0xD9A3AB);

	private static final Color MID_GRAY = new Color(0x8E8E96);
	private static final Color LIGHT_GRAY = new Color(0xC4C4CA);

	private static final String[] NAMES = {"Peak in its window", "Target over background", "C around a peak",
			"One red stick", "Target and decoy", "Peak in brackets", "Magnified peak", "Background to target",
			"Peptide cloud", "Cx monogram"};

	private IconOptions() {
	}

	public static void main(String[] args) throws IOException {
		if (args.length < 1) {
			System.err.println("Usage: IconOptions <output.png> [option numbers]");
			System.exit(1);
		}
		int cell = 340;
		int height = 410;
		int[] chosen = args.length > 1 ? java.util.Arrays.stream(args, 1, args.length).mapToInt(n -> Integer.parseInt(n) - 1).toArray()
				: java.util.stream.IntStream.range(0, NAMES.length).toArray();
		int columns = Math.min(5, chosen.length);
		BufferedImage sheet = new BufferedImage(cell * columns, height * ((chosen.length + 4) / 5), BufferedImage.TYPE_INT_RGB);
		Graphics2D g = sheet.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		for (int n = 0; n < chosen.length; n++) {
			int i = chosen[n];
			int x = n % 5 * cell;
			int y = n / 5 * height;
			paint(g, i, x + 42, y + 24, 256);
			g.setColor(TEXT);
			g.setFont(new Font("Dialog", Font.BOLD, 22));
			g.drawString(i + 1 + ". " + NAMES[i], x + 42, y + 318);
			paint(g, i, x + 42, y + 338, 48);
			paint(g, i, x + 106, y + 346, 32);
			paint(g, i, x + 154, y + 354, 16);
		}
		g.dispose();
		ImageIO.write(sheet, "png", new File(args[0]));
	}

	/** Draws icon {@code index} on a 64 x 64 grid scaled to {@code size} pixels. */
	private static void paint(Graphics2D sheet, int index, int x, int y, int size) {
		Graphics2D g = smooth(sheet);
		g.translate(x, y);
		g.scale(size / 64.0, size / 64.0);
		switch (index) {
		case 0 -> {
			tile(g, BLUE);
			box(g, new Color(255, 255, 255, 60), 22, 8, 20, 48, 6);
			stroke(g, LIGHT_RED, 4);
			path(g, 9, 50, 9, 42);
			path(g, 16, 50, 16, 35);
			path(g, 48, 50, 48, 38);
			path(g, 55, 50, 55, 44);
			stroke(g, Color.WHITE, 10);
			path(g, 32, 49, 32, 15);
			stroke(g, RED, 5.5f);
			path(g, 32, 49, 32, 15);
		}
		case 1 -> {
			// Gray peaks are the background peptides; the red one is the scheduled target.
			tile(g, Color.WHITE);
			// Narrowed so the outermost peaks stay inside the tile.
			g.translate(32, 0);
			g.scale(0.78, 1);
			g.translate(-32, 0);
			stroke(g, LIGHT_GRAY, 2.4f);
			curve(g, 19, 52, 36);
			curve(g, 46, 52, 30);
			curve(g, 37, 52, 20);
			stroke(g, MID_GRAY, 2.4f);
			curve(g, 14, 52, 22);
			curve(g, 50, 52, 17);
			curve(g, 41, 52, 34);
			curve(g, 25, 52, 13);
			stroke(g, RED, 4);
			curve(g, 30, 52, 44);
			stroke(g, BLUE, 3);
			path(g, 6, 53, 58, 53);
		}
		case 2 -> {
			stroke(g, BLUE, 9);
			g.draw(new Arc2D.Double(8, 8, 48, 48, 45, 270, Arc2D.OPEN));
			stroke(g, RED, 4.5f);
			curve(g, 40, 41, 20);
		}
		case 3 -> {
			tile(g, BLUE);
			double[] heights = {14, 24, 18, 42, 12, 28, 16};
			for (int i = 0; i < heights.length; i++) {
				stroke(g, i == 3 ? Color.WHITE : LIGHT_BLUE, i == 3 ? 7.5f : 4);
				path(g, 11 + i * 7, 52, 11 + i * 7, 52 - heights[i]);
				if (i == 3) {
					stroke(g, RED, 4);
					path(g, 32, 52, 32, 10);
				}
			}
		}
		case 4 -> {
			tile(g, Color.WHITE);
			g.setColor(new Color(20, 48, 110, 200));
			g.fill(bell(24, 52, 30));
			g.setColor(new Color(126, 17, 34, 200));
			g.fill(bell(41, 52, 42));
			stroke(g, TEXT, 2.4f);
			path(g, 6, 52, 58, 52);
		}
		case 5 -> {
			tile(g, RED);
			stroke(g, Color.WHITE, 5);
			path(g, 18, 13, 10, 13, 10, 51, 18, 51);
			path(g, 46, 13, 54, 13, 54, 51, 46, 51);
			stroke(g, Color.WHITE, 4);
			curve(g, 32, 47, 30);
		}
		case 6 -> {
			stroke(g, BLUE, 6);
			g.draw(new Ellipse2D.Double(6, 6, 40, 40));
			stroke(g, BLUE, 9);
			path(g, 42, 42, 55, 55);
			stroke(g, LIGHT_BLUE, 3);
			path(g, 16, 35, 16, 29);
			path(g, 37, 35, 37, 27);
			stroke(g, RED, 4);
			curve(g, 26, 35, 21);
		}
		case 7 -> {
			tile(g, Color.WHITE);
			g.setColor(BLUE);
			for (int row = 0; row < 4; row++) {
				for (int column = 0; column < 3; column++) dot(g, 10 + column * 8, 17 + row * 10, 3.2);
			}
			stroke(g, BLUE, 3.5f);
			path(g, 33, 32, 42, 32);
			path(g, 38, 27, 43, 32, 38, 37);
			g.setColor(RED);
			dot(g, 53, 32, 7);
		}
		case 8 -> {
			tile(g, BLUE);
			g.setColor(LIGHT_BLUE);
			double[][] cloud = {{13, 17}, {24, 11}, {39, 13}, {51, 20}, {10, 31}, {54, 34}, {15, 46}, {27, 53}, {42, 52},
					{51, 46}, {21, 24}, {43, 26}, {22, 41}, {42, 40}};
			for (double[] p : cloud) dot(g, p[0], p[1], 3);
			g.setColor(Color.WHITE);
			dot(g, 32, 32, 11);
			g.setColor(RED);
			dot(g, 32, 32, 8);
		}
		default -> {
			tile(g, RED);
			stroke(g, Color.WHITE, 6);
			g.draw(new Arc2D.Double(10, 9, 24, 25, 50, 260, Arc2D.OPEN));
			stroke(g, LIGHT_BLUE, 5);
			path(g, 39, 18, 52, 33);
			path(g, 52, 18, 39, 33);
			// Chromatogram: low background peaks around one tall one.
			stroke(g, LIGHT_RED, 2.2f);
			curve(g, 23, 55, 7);
			curve(g, 41, 55, 9);
			stroke(g, Color.WHITE, 2.6f);
			curve(g, 32, 55, 15);
			path(g, 6, 55, 58, 55);
		}
		}
		g.dispose();
	}

	private static void tile(Graphics2D g, Color fill) {
		box(g, fill, 0, 0, 64, 64, 14);
		if (fill.equals(Color.WHITE)) {
			stroke(g, BLUE, 2);
			g.draw(new RoundRectangle2D.Double(1, 1, 62, 62, 13, 13));
		}
	}

	private static void box(Graphics2D g, Color fill, double x, double y, double width, double height, double arc) {
		g.setColor(fill);
		g.fill(new RoundRectangle2D.Double(x, y, width, height, arc, arc));
	}

	private static void stroke(Graphics2D g, Color color, float width) {
		g.setColor(color);
		g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	}

	private static void dot(Graphics2D g, double x, double y, double radius) {
		g.fill(new Ellipse2D.Double(x - radius, y - radius, 2 * radius, 2 * radius));
	}

	private static void path(Graphics2D g, double... points) {
		if (points.length == 4) {
			g.draw(new Line2D.Double(points[0], points[1], points[2], points[3]));
			return;
		}
		Path2D path = new Path2D.Double();
		path.moveTo(points[0], points[1]);
		for (int i = 2; i < points.length; i += 2) path.lineTo(points[i], points[i + 1]);
		g.draw(path);
	}

	/** A chromatographic peak of the given height centred on {@code x}. */
	private static Path2D bell(double x, double base, double height) {
		Path2D path = new Path2D.Double();
		path.moveTo(x - 17, base);
		path.curveTo(x - 7, base, x - 7, base - height, x, base - height);
		path.curveTo(x + 7, base - height, x + 7, base, x + 17, base);
		return path;
	}

	private static void curve(Graphics2D g, double x, double base, double height) {
		g.draw(bell(x, base, height));
	}
}
