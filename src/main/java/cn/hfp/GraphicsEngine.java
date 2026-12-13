package cn.hfp;

import static cn.hfp.Studio.*;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.List;
import javax.imageio.ImageIO;

record Dot(double x, double y) {}

record StrokePath(double size, List<Dot> points) {}

final class GraphicsEngine {
  static {
    ImageIO.setUseCache(false);
  }

  static BufferedImage decode(byte[] data) {
    try (var in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
      var readers = ImageIO.getImageReaders(in);
      check(readers.hasNext(), "图片格式无效");
      var r = readers.next();
      try {
        r.setInput(in, true, true);
        check(List.of("png", "jpeg").contains(r.getFormatName().toLowerCase()), "仅支持 PNG / JPG");
        int w = r.getWidth(0), h = r.getHeight(0);
        check(
            Math.max(w, h) <= 4096 && Math.min(w, h) >= 32 && (long) w * h <= 9000000,
            "图片过小或过大，请调整大小");
        return r.read(0);
      } finally {
        r.dispose();
      }
    } catch (IOException e) {
      throw error(400, "无法读取图片");
    }
  }

  static byte[] png(BufferedImage image) throws IOException {
    var bytes = new ByteArrayOutputStream();
    ImageIO.write(image, "png", bytes);
    return bytes.toByteArray();
  }

  static BufferedImage mask(int w, int h, Scene p) {
    var mask = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
    var g = mask.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, w, h);
    g.setComposite(AlphaComposite.Clear);
    for (var line : p.strokes()) {
      var prev = line.points().getFirst();
      g.setStroke(
          new BasicStroke((float) line.size(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      for (var next : line.points()) {
        g.draw(new Line2D.Double(prev.x(), prev.y(), next.x() + .01, next.y() + .01));
        prev = next;
      }
    }
    g.dispose();
    return mask;
  }

  // Only copy provider pixels inside the authorized edit region.
  static void repair(BufferedImage room, BufferedImage edit, BufferedImage mask) {
    int w = room.getWidth(), h = room.getHeight();
    var bg = room.createGraphics();
    var scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
    var s = scaled.createGraphics();
    s.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    s.drawImage(edit, 0, 0, w, h, null);
    s.setComposite(AlphaComposite.DstOut);
    s.drawImage(mask, 0, 0, null);
    s.dispose();
    bg.drawImage(scaled, 0, 0, null);
    bg.dispose();
  }

  static void compose(BufferedImage room, BufferedImage product, Layer p) {
    var g = room.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    var original = g.getTransform();
    g.translate(p.x(), p.y());
    g.rotate(Math.toRadians(p.rotation()));
    double w = p.width(), h = w * product.getHeight() / product.getWidth();
    g.translate(0, h * .46);
    g.scale(w * .57, h * .15);
    g.setPaint(
        new RadialGradientPaint(
            0,
            0,
            1,
            new float[] {0, .68f, 1},
            new Color[] {
              new Color(32, 17, 5, 165), new Color(38, 21, 10, 92), new Color(0, 0, 0, 0)
            }));
    g.fill(new Ellipse2D.Double(-1, -1, 2, 2));
    g.setTransform(original);
    g.translate(p.x(), p.y());
    g.rotate(Math.toRadians(p.rotation()));
    g.scale((p.flipX() ? -1 : 1) * w / product.getWidth(), h / product.getHeight());
    g.translate(-product.getWidth() / 2., -product.getHeight() / 2.);
    g.drawImage(product, 0, 0, null);
    g.dispose();
  }

  static void label(BufferedImage room, boolean ai) {
    var g = room.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    int sz = Math.max(11, room.getWidth() / 64);
    g.setFont(new Font("SansSerif", Font.BOLD, sz));
    String label = ai ? "AI GENERATED · HFP" : "HFP · PREVIEW";
    int tw = g.getFontMetrics().stringWidth(label);
    g.setColor(new Color(0, 0, 0, 105));
    g.fillRoundRect(10, 10, tw + sz, 2 * sz, sz / 2, sz / 2);
    g.setColor(Color.WHITE);
    g.drawString(label, 10 + sz / 2, 10 + sz * 4 / 3);
    g.dispose();
  }
}
