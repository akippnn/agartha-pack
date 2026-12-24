package xyz.agartha.helper;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.swing.*;
/** Draws the contents of the update window to a picture, without showing a window on the screen. */
public class WindowShot {
	static void layout(Component c) {
		if (c instanceof Container k) {
			k.doLayout();
			for (Component x : k.getComponents()) layout(x);
		}
	}
	public static void main(String[] a) throws Exception {
		UpdateWindow w = new UpdateWindow(false);
		w.title("Updating Agartha: 2 new mods, 1 updated mod");
		if (a.length > 1) w.changes(Files.readAllLines(Path.of(a[1])).stream().map(l -> l.split("\t", -1)).toList());
		w.status("Downloading");
		w.progress(14_200_000L, 41_000_000L);
		w.skippable(true);
		SwingUtilities.invokeAndWait(() -> {
			JComponent c = w.contents();
			Dimension d = c.getPreferredSize();
			c.setSize(d);
			layout(c);
			BufferedImage img = new BufferedImage(d.width * 2, d.height * 2, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			g.scale(2, 2);
			g.setColor(Color.WHITE);
			g.fillRect(0, 0, d.width, d.height);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			c.paint(g);
			g.dispose();
			try {
				javax.imageio.ImageIO.write(img, "png", new java.io.File(a[0]));
			} catch (java.io.IOException e) {
				throw new RuntimeException(e);
			}
		});
		System.exit(0);
	}
}
