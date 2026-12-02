import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;

/** Generates the DataDiff Studio icon: PNGs and a multi-resolution Windows ICO.  Run: java packaging/IconGenerator.java <outDir> */
public class IconGenerator {
    static BufferedImage draw(int s) {
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        double u = s / 256.0;
        g.setColor(new Color(0x262D3C));
        g.fill(new RoundRectangle2D.Double(0, 0, s, s, 52 * u, 52 * u));
        cylinder(g, u, 38, 62, 88, 132, new Color(0x2D6FB5), new Color(0x3498DB));   // source
        cylinder(g, u, 130, 62, 88, 132, Color.WHITE, new Color(0xD3DDE6));          // target
        // equals-style comparison bars between the two
        g.setColor(new Color(0x262D3C));
        g.fill(new RoundRectangle2D.Double(104 * u, 120 * u, 48 * u, 14 * u, 4 * u, 4 * u));
        g.fill(new RoundRectangle2D.Double(104 * u, 144 * u, 48 * u, 14 * u, 4 * u, 4 * u));
        g.setColor(Color.WHITE);
        g.fill(new RoundRectangle2D.Double(110 * u, 124 * u, 36 * u, 6 * u, 3 * u, 3 * u));
        g.fill(new RoundRectangle2D.Double(110 * u, 148 * u, 36 * u, 6 * u, 3 * u, 3 * u));
        g.dispose();
        return img;
    }

    static void cylinder(Graphics2D g, double u, double x, double y, double w, double h, Color body, Color top) {
        double e = 26;
        Path2D p = new Path2D.Double();
        p.moveTo(x * u, (y + e / 2) * u);
        p.lineTo(x * u, (y + h - e / 2) * u);
        p.append(new Arc2D.Double(x * u, (y + h - e) * u, w * u, e * u, 180, 180, Arc2D.OPEN), true);
        p.lineTo((x + w) * u, (y + e / 2) * u);
        p.closePath();
        g.setColor(body);
        g.fill(p);
        g.fill(new Ellipse2D.Double(x * u, y * u, w * u, e * u));
        g.setColor(top);
        g.fill(new Ellipse2D.Double((x + 2) * u, (y + 1) * u, (w - 4) * u, (e - 3) * u));
    }

    static byte[] png(BufferedImage i) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ImageIO.write(i, "png", o);
        return o.toByteArray();
    }

    static void le16(OutputStream o, int v) throws IOException { o.write(v & 255); o.write((v >> 8) & 255); }
    static void le32(OutputStream o, int v) throws IOException { le16(o, v); le16(o, v >> 16); }

    public static void main(String[] a) throws Exception {
        File out = new File(a.length > 0 ? a[0] : ".");
        out.mkdirs();
        BufferedImage big = draw(1024);
        for (int s : new int[] { 64, 256, 512 }) {
            BufferedImage r = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = r.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(big.getScaledInstance(s, s, Image.SCALE_SMOOTH), 0, 0, null);
            g.dispose();
            try (FileOutputStream f = new FileOutputStream(new File(out, "datadiff-" + s + ".png"))) { f.write(png(r)); }
        }
        int[] sizes = { 16, 24, 32, 48, 64, 128, 256 };
        byte[][] data = new byte[sizes.length][];
        for (int i = 0; i < sizes.length; i++) data[i] = png(draw(sizes[i]));  // drawn natively at each size for crisp edges
        try (FileOutputStream f = new FileOutputStream(new File(out, "datadiff.ico"))) {
            le16(f, 0); le16(f, 1); le16(f, sizes.length);
            int off = 6 + 16 * sizes.length;
            for (int i = 0; i < sizes.length; i++) {
                f.write(sizes[i] == 256 ? 0 : sizes[i]); f.write(sizes[i] == 256 ? 0 : sizes[i]); f.write(0); f.write(0);
                le16(f, 1); le16(f, 32); le32(f, data[i].length); le32(f, off);
                off += data[i].length;
            }
            for (byte[] d : data) f.write(d);
        }
    }
}
