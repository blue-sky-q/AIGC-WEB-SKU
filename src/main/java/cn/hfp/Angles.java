package cn.hfp;

import static cn.hfp.Studio.*;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

// A view sheet is 3 banks of 24 square photographs, each bank laid out in 8 columns.
final class Angles {
  static int yaw(int frame) {
    return (frame % 24 * 15 + 180) % 360 - 180;
  }

  static int pitch(int frame) {
    return switch (frame / 24) {
      case 0 -> 0;
      case 1 -> -12;
      default -> 12;
    };
  }

  static void validate(boolean multi, double yaw, double pitch) {
    if (multi) {
      check(
          yaw >= -180
              && yaw <= 180
              && yaw % 15 == 0
              && pitch >= -12
              && pitch <= 12
              && pitch % 12 == 0,
          "多视角素材没有该角度");
    } else {
      check(
          Math.abs(yaw) <= 45 && Math.abs(pitch) <= 30 && yaw % 1 == 0 && pitch % 1 == 0,
          "单图左右最多 45°，俯仰最多 30°");
    }
  }

  // Inverse project the photo plane about its center. No inferred side/back pixels.
  // Keep the original width as the unit of placement, with transparent side margins.
  static BufferedImage project(BufferedImage source, double yaw, double pitch) {
    validate(false, yaw, pitch);
    if (yaw == 0 && pitch == 0) return source;
    int sw = source.getWidth(), sh = source.getHeight();
    double a = Math.toRadians(yaw), b = Math.toRadians(pitch);
    double ca = Math.cos(a), sa = Math.sin(a), cb = Math.cos(b), sb = Math.sin(b);
    double focal = 2.3 * Math.hypot(sw, sh);
    double left = Double.POSITIVE_INFINITY, right = -left, top = left, bottom = -left;
    for (double x : new double[] {-sw * .5, sw * .5}) {
      for (double y : new double[] {-sh * .5, sh * .5}) {
        double k = 1 + (sa * x - ca * sb * y) / focal;
        double u = (ca * x + sa * sb * y) / k, v = cb * y / k;
        left = Math.min(left, u);
        right = Math.max(right, u);
        top = Math.min(top, v);
        bottom = Math.max(bottom, v);
      }
    }
    double span = Math.max(sw, right - left), height = bottom - top;
    double scale = Math.min(1, 1280 / Math.max(span, height));
    int w = (int) Math.ceil(span * scale), h = (int) Math.ceil(height * scale);
    var src = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB_PRE);
    var g = src.createGraphics();
    g.drawImage(source, 0, 0, null);
    g.dispose();
    int[] in = ((DataBufferInt) src.getRaster().getDataBuffer()).getData();
    var out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE);
    int[] pixels = ((DataBufferInt) out.getRaster().getDataBuffer()).getData();
    for (int j = 0; j < h; j++) {
      double v = (j + .5 - h * .5) / scale + (top + bottom) * .5;
      for (int i = 0; i < w; i++) {
        double u = (i + .5 - w * .5) / scale + (left + right) * .5;
        double y = v / cb, x = (u - sa * sb * y) / ca;
        double k = 1 - (sa * x - ca * sb * y) / focal;
        if (k <= 0) continue;
        x = x / k + (sw - 1) * .5;
        y = y / k + (sh - 1) * .5;
        if (x < 0 || y < 0 || x > sw - 1 || y > sh - 1) continue;
        int ix = (int) x, iy = (int) y, idx = iy * sw + ix;
        int stepX = ix + 1 < sw ? 1 : 0, stepY = iy + 1 < sh ? sw : 0;
        double fx = x - ix, fy = y - iy;
        int c = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
          double t = (in[idx] >>> shift & 255) * (1 - fx) + (in[idx + stepX] >>> shift & 255) * fx;
          double btm =
              (in[idx + stepY] >>> shift & 255) * (1 - fx)
                  + (in[idx + stepX + stepY] >>> shift & 255) * fx;
          c |= (int) (t * (1 - fy) + btm * fy + .5) << shift;
        }
        pixels[j * w + i] = c;
      }
    }
    return out;
  }
}
