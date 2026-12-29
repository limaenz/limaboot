import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Render the 16:9 DeX background offline. No font or network dependencies. */
public class Vanta {
    static Color silver(int level) { return new Color(level, level, level); }

    public static void main(String[] args) throws Exception {
        int w = 3840, h = 2160;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(2, 2);
        g.translate(960, 540);
        // A stack of offset elliptical blades. Preserve a quiet center and side margins.
        for (int i = 0; i < 105; i++) {
            double t = i / 104.0;
            double a = -0.63 + 2.58 * t;
            double x = 108 * Math.cos(4.2 * t), y = 42 * Math.sin(6.28 * t);
            double rx = 960 - 755 * t, ry = 462 - 265 * t;
            AffineTransform transform = g.getTransform();
            g.translate(x, y);
            g.rotate(a);
            Shape blade = new Ellipse2D.Double(-rx, -ry, rx * 2, ry * 2);
            double f = Math.pow(Math.sin(Math.PI * t), 0.8);
            int l = (int)(f * (20 + 100 * Math.pow(Math.cos(t * 7), 6)));
            float dx = (float)(rx * Math.cos(2.9 * t + 0.2));
            float dy = (float)(ry * Math.sin(2.9 * t + 0.2));
            g.setPaint(new GradientPaint(-dx, -dy, silver(l / 5), dx, dy, Color.BLACK));
            g.fill(blade);
            g.setStroke(new BasicStroke(1.05f));
            g.setPaint(new LinearGradientPaint(-dx, -dy, dx, dy,
                new float[]{0, .24f, .55f, .85f, 1},
                new Color[]{silver(l), silver(l/3), silver(3), silver(l/4), silver(l)}));
            g.draw(blade);
            g.setTransform(transform);
        }
        g.translate(-24, -27);
        g.scale(2.28, 2.28);
        g.setColor(silver(226));
        g.fillPolygon(new int[]{7,12,7,22,20,0}, new int[]{2,2,17,17,22,22}, 6);
        g.fillPolygon(new int[]{15,20,16,11}, new int[]{2,2,14,14}, 4);
        g.dispose();
        if (!ImageIO.write(image, "png", new File(args[0]))) throw new IllegalStateException();
    }
}
