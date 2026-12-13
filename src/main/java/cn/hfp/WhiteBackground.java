package cn.hfp;

import static cn.hfp.Studio.check;

import java.awt.image.BufferedImage;

/**
 * Flood fill only neutral, near-white pixels reachable from a border. Suitable for catalogue photos
 * with a plain white backdrop.
 */
final class WhiteBackground {
  static BufferedImage remove(BufferedImage src) {
    int w = src.getWidth(), h = src.getHeight();
    int[] pixels = src.getRGB(0, 0, w, h, null, 0, w);
    int[] queue = new int[pixels.length];
    int head = 0, tail = 0;
    for (int i = 0; i < pixels.length; i++) {
      if (i < w || i >= pixels.length - w || i % w == 0 || i % w == w - 1) {
        if (clear(pixels, i)) queue[tail++] = i;
      }
    }
    while (head < tail) {
      int i = queue[head++];
      if (i % w != 0 && clear(pixels, i - 1)) queue[tail++] = i - 1;
      if (i % w != w - 1 && clear(pixels, i + 1)) queue[tail++] = i + 1;
      if (i >= w && clear(pixels, i - w)) queue[tail++] = i - w;
      if (i < pixels.length - w && clear(pixels, i + w)) queue[tail++] = i + w;
    }
    check(tail > 0, "未识别到纯白背景，请改用透明底 PNG");
    int l = w, t = h, r = -1, b = -1;
    for (int i = 0; i < pixels.length; i++) {
      if ((pixels[i] >>> 24) > 10) {
        l = Math.min(l, i % w);
        r = Math.max(r, i % w);
        t = Math.min(t, i / w);
        b = Math.max(b, i / w);
      }
    }
    check(r - l >= 31 && b - t >= 31, "未识别到足够大的商品主体");
    var out = new BufferedImage(r - l + 1, b - t + 1, BufferedImage.TYPE_INT_ARGB);
    out.setRGB(0, 0, r - l + 1, b - t + 1, pixels, t * w + l, w);
    return out;
  }

  private static boolean clear(int[] px, int i) {
    int v = px[i];
    if (v == 0) return false;
    if ((v >>> 24) > 0 && Math.min((v >> 16) & 255, Math.min((v >> 8) & 255, v & 255)) < 242)
      return false;
    px[i] = 0;
    return true;
  }
}
