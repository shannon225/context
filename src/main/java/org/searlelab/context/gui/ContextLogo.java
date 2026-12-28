package org.searlelab.context.gui;

import static org.searlelab.context.gui.ContextTheme.*;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Taskbar;
import java.awt.font.TextLayout;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.stream.IntStream;

import javax.swing.JFrame;

/**
 * The Context logo and icon: the scheduled target's peak in red over the gray background peptides. The logo carries the
 * name; the icon is the chromatograms alone, for places too small for it. Neither has a box or background.
 */
final class ContextLogo {
	private static final Color MID_GRAY = new Color(0x8E8E96);
	private static final Color LIGHT_GRAY = new Color(0xC4C4CA);

	private ContextLogo() {
	}

	/** Draws into the square of side {@code size} at (x, y); {@code named} adds "Context" under the peaks. */
	static void paint(Graphics graphics, int x, int y, int size, boolean named) {
		Graphics2D g = smooth(graphics);
		g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.translate(x, y);
		g.scale(size / 64.0, size / 64.0);
		g.translate(32, 32);
		g.scale(named ? 1.1 : 1.13, named ? 1.1 : 1.13);
		g.translate(-32, named ? -32.5 : -26);
		double[][] background = {{19, 36}, {46, 30}, {37, 20}, {14, 22}, {50, 17}, {41, 34}, {25, 13}};
		for (int i = 0; i < background.length; i++) {
			stroke(g, i < 3 ? LIGHT_GRAY : MID_GRAY, 1.9f);
			g.draw(bell(background[i][0], background[i][1]));
		}
		stroke(g, RED, 3.2f);
		g.draw(bell(30, 44));
		stroke(g, BLUE, 2.2f);
		g.draw(new Line2D.Double(7, 44, 57, 44));
		if (named) {
			Font font = new Font("Arial", Font.BOLD, 13);
			if (!font.getFamily().equals("Arial")) font = new Font("Liberation Sans", Font.BOLD, 13);
			g.setFont(font);
			g.setColor(BLUE);
			g.drawString("Context", 32 - new TextLayout("Context", font, g.getFontRenderContext()).getAdvance() / 2, 57);
		}
		g.dispose();
	}

	/** The window and taskbar icon, at the sizes desktops ask for. */
	static void setIcons(JFrame frame) {
		List<Image> icons = IntStream.of(16, 32, 48, 64, 128, 256).<Image>mapToObj(size -> {
			BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = image.createGraphics();
			paint(g, 0, 0, size, false);
			g.dispose();
			return image;
		}).toList();
		frame.setIconImages(icons);
		// macOS ignores the frame's icon and only takes it through the taskbar.
		if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
			Taskbar.getTaskbar().setIconImage(icons.get(icons.size() - 1));
		}
	}

	/** One peak; {@code x} is squeezed towards the centre so the outer peaks stay inside the square. */
	private static Path2D bell(double x, double height) {
		double centre = 32 + (x - 32) * 0.78;
		double top = 43 - height * 0.8;
		Path2D path = new Path2D.Double();
		path.moveTo(centre - 13, 43);
		path.curveTo(centre - 5.4, 43, centre - 5.4, top, centre, top);
		path.curveTo(centre + 5.4, top, centre + 5.4, 43, centre + 13, 43);
		return path;
	}

	private static void stroke(Graphics2D g, Color color, float width) {
		g.setColor(color);
		g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
	}
}
