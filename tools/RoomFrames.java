package cn.hfp;

import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;

/** Run against the built V1.2 classes with demo assets directory and output directory as args. */
public final class RoomFrames {
  public static void main(String[] args) throws Exception {
    Path demo = Path.of(args[0]), out = Files.createDirectories(Path.of(args[1]));
    var atlas = ImageIO.read(demo.resolve("chair360.png").toFile());
    int n = atlas.getWidth() / 8;
    var sofa = ImageIO.read(demo.resolve("0.png").toFile());
    var table = ImageIO.read(demo.resolve("4.png").toFile());
    for (int yaw : new int[]{0,45,90,135,180}) {
      BufferedImage room = ImageIO.read(demo.resolve("room.jpg").toFile());
      int frame = yaw / 15;
      var chair = atlas.getSubimage((frame % 8) * n, (frame / 8) * n, n, n);
      GraphicsEngine.compose(room, sofa, new Layer("SFA-001", 1, 864, 629, 790, 0, false, 0, 0));
      GraphicsEngine.compose(room, chair, new Layer("CHR-360", 1, 298, 700, 448, 0, false, yaw, 0));
      GraphicsEngine.compose(room, table, new Layer("TBL-001", 1, 826, 810, 452, 0, false, 0, 0));
      ImageIO.write(room, "png", out.resolve(String.format("%03d.png", yaw)).toFile());
    }
  }
}
