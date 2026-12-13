package cn.hfp;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:tests;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
      "spring.datasource.username=sa",
      "spring.datasource.password=",
      "studio.demo=true",
      "studio.limit=5"
    })
@AutoConfigureMockMvc
class StudioTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  static final String API = "/api/v1/", R = API + "ai-renders";

  MockHttpSession session(User u) {
    var s = new MockHttpSession();
    s.setAttribute("user", u);
    return s;
  }

  JsonNode call(MockHttpServletRequestBuilder req, MockHttpSession s, int expected)
      throws Exception {
    var bytes =
        mvc.perform(req.header("X-Studio", "studio").session(s))
            .andExpect(status().is(expected))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    return json.readTree(bytes);
  }

  MockHttpServletRequestBuilder send(String path, Object body) throws Exception {
    return post(path).contentType("application/json").content(json.writeValueAsBytes(body));
  }

  @Test
  void workflow() throws Exception {
    var a = session(Auth.DESIGNER);
    var manager = session(Auth.samples.get(1));
    var foreign = session(Auth.samples.get(2));
    var w = call(get(API + "workspace"), a, 200);
    var r = w.get("rooms").get(0);
    var sku = w.get("products").get(0).get("id").asText();
    String room = r.get("id").asText(), photo = r.get("photo").asText();
    var design =
        new Design(
            r.get("project_id").asText(),
            room,
            sku,
            photo,
            json.valueToTree(
                Map.of(
                    "x",
                    825,
                    "y",
                    615,
                    "width",
                    760,
                    "rotation",
                    10,
                    "flipX",
                    true,
                    "strokes",
                    List.of())),
            "local",
            Studio.id());
    int before = call(get(R + "?roomId=" + room), a, 200).size();
    String id = call(send(R, design), a, 200).get("id").asText();
    assertEquals(id, call(send(R, design), a, 200).get("id").asText());
    assertEquals(before + 1, call(get(R + "?roomId=" + room), a, 200).size());
    call(get(API + "assets/" + photo), foreign, 404);
    call(get(R + "/" + id), foreign, 404);
    call(get(R + "/" + id), session(new User(Auth.DESIGNER.tenant(), "别的设计师", false)), 404);
    mvc.perform(get(API + "assets/" + photo)).andExpect(status().isUnauthorized());
    String path = R + "/" + id;
    JsonNode current = null;
    for (int i = 0; i < 80; i++) {
      Thread.sleep(150);
      current = call(get(path), a, 200);
      if (current.get("output_asset").isTextual()) break;
    }
    assertEquals("SUCCEEDED", current.get("status").asText());
    mvc.perform(get(path + "/result").session(a))
        .andExpect(status().isOk())
        .andExpect(content().contentType("image/png"));
    call(get(API + "assets/" + current.get("output_asset").asText()), foreign, 404);
    var approve = new Review(true, "通过");
    call(send(path + "/review", approve), manager, 400);
    call(send(path + "/confirm", Map.of()), a, 200);
    call(send(path + "/review", approve), a, 403);
    call(send(path + "/review", new Review(false, "")), manager, 400);
    call(send(path + "/review", approve), manager, 200);
    call(send(path + "/review", approve), manager, 400);
    assertEquals(
        id, call(get(API + "workspace"), manager, 200).get("rooms").get(0).get("adopted").asText());
    var retry = call(send(path + "/retry", new Retry(Studio.id())), a, 200);
    assertEquals(id, retry.get("parent_id").asText());
    assertNotEquals(id, retry.get("id").asText());
  }

  @Test
  void rejectInvalidLayersEvenWhenSelectedProductIsValid() throws Exception {
    var a = session(Auth.DESIGNER);
    var w = call(get(API + "workspace"), a, 200);
    var room = w.path("rooms").get(0);
    String sku = w.path("products").get(0).path("id").asText();
    var other =
        call(get(API + "workspace"), session(Auth.samples.get(2)), 200)
            .path("products")
            .get(0)
            .path("id")
            .asText();
    var valid = new Layer(sku, null, 300, 300, 300, 0, false);
    var foreign = new Layer(other, null, 300, 300, 300, 0, false);
    var stale = new Layer(sku, 99, 300, 300, 300, 0, false);
    var invalid = new Layer(sku, null, -1, 300, 300, 0, false);
    for (var layers :
        List.of(
            List.<Layer>of(),
            Collections.nCopies(13, valid),
            List.of(valid, foreign),
            List.of(valid, stale),
            List.of(valid, invalid))) {
      var d =
          new Design(
              room.path("project_id").asText(),
              room.path("id").asText(),
              sku,
              room.path("photo").asText(),
              json.valueToTree(new Scene(layers, 0, List.of())),
              "local",
              Studio.id());
      call(send(R + "/draft", d), a, layers.contains(foreign) ? 404 : 400);
    }
  }

  @Test
  void paintBackToFront() {
    var room = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    for (int i = 0; i < 2; i++) {
      var product = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
      var g = product.createGraphics();
      g.setColor(i == 0 ? java.awt.Color.RED : java.awt.Color.BLUE);
      g.fillRect(0, 0, 100, 100);
      g.dispose();
      GraphicsEngine.compose(
          room, product, new Layer("sku" + i, 1, 150 + 50 * i, 150, 100, 0, false));
    }
    assertEquals(0xffff0000, room.getRGB(125, 150));
    assertEquals(0xff0000ff, room.getRGB(175, 150));
    assertEquals(0xff0000ff, room.getRGB(225, 150));
  }

  @Test
  void angleViewsAreDistinctAndTenantScoped() throws Exception {
    var a = session(Auth.DESIGNER);
    var w = call(get(API + "workspace"), a, 200);
    JsonNode chair = null;
    for (var product : w.path("products"))
      if (product.path("code").asText().equals("CHR-360")) chair = product;
    assertNotNull(chair);
    assertEquals(72, chair.path("frames").asInt());
    String path = API + "products/" + chair.path("id").asText() + "/view?yaw=";
    var seen = new HashSet<Integer>();
    for (String args : List.of("0&pitch=0", "90&pitch=0", "180&pitch=0", "90&pitch=12")) {
      byte[] png =
          mvc.perform(get(path + args).session(a))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsByteArray();
      assertTrue(seen.add(Arrays.hashCode(png)));
    }
    call(get(path + "14&pitch=0"), a, 400);
    call(get(path + "90&pitch=0"), session(Auth.samples.get(2)), 404);
    var room = w.path("rooms").get(0);
    var id = chair.path("id").asText();
    var layers =
        List.of(
            new Layer(id, 1, 400, 500, 300, 15, true, 90, 12),
            new Layer(id, 1, 700, 500, 300, 0, false, -135, -12));
    var d =
        new Design(
            room.path("project_id").asText(),
            room.path("id").asText(),
            id,
            room.path("photo").asText(),
            json.valueToTree(new Scene(layers, 0, List.of())),
            "local",
            Studio.id());
    var draft = call(send(R + "/draft", d), a, 200);
    assertEquals(
        layers, json.readValue(draft.path("placement_json").asText(), Scene.class).layers());
  }

  @Test
  void photoProjectionIsBoundedAndReversibleAtZero() {
    var img = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
    var g = img.createGraphics();
    g.setColor(java.awt.Color.RED);
    g.fillRect(0, 0, 200, 100);
    g.dispose();
    assertSame(img, Angles.project(img, 0, 0));
    var tilted = Angles.project(img, 40, 10);
    assertEquals(0, tilted.getRGB(0, 0));
    assertEquals(0xffff0000, tilted.getRGB(tilted.getWidth() / 2, tilted.getHeight() / 2));
    assertThrows(Exception.class, () -> Angles.project(img, 46, 0));
    assertThrows(Exception.class, () -> Angles.project(img, 0, -31));
  }

  @Test
  void boundsAndMask() {
    var dot = new Dot(50, 50);
    var p =
        new Scene(
            List.of(new Layer("chair", 1, 50, 50, 50, 0, false)),
            0,
            List.of(new StrokePath(14, List.of(dot))));
    p.validate(100, 100);
    assertThrows(Exception.class, () -> p.validate(10, 10));
    var mask = GraphicsEngine.mask(100, 100, p);
    var src = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    var edit = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    var g = edit.createGraphics();
    g.setColor(java.awt.Color.RED);
    g.fillRect(0, 0, 100, 100);
    g.dispose();
    GraphicsEngine.repair(src, edit, mask);
    assertEquals(0xffff0000, src.getRGB(50, 50));
    for (int i = 0; i < 100; i++)
      for (int j = 0; j < 100; j++)
        if (mask.getRGB(i, j) != 0) assertEquals(0xff000000, src.getRGB(i, j));
  }

  @Test
  void whiteBackground() {
    var image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
    var g = image.createGraphics();
    g.setColor(java.awt.Color.WHITE);
    g.fillRect(0, 0, 100, 100);
    g.setColor(java.awt.Color.BLACK);
    g.fillOval(10, 10, 80, 80);
    g.setColor(java.awt.Color.WHITE);
    g.fillRect(45, 45, 10, 10);
    g.dispose();
    var cut = WhiteBackground.remove(image);
    assertTrue(cut.getWidth() <= 80);
    assertEquals(0, cut.getRGB(0, 0));
    assertEquals(0xffffffff, cut.getRGB(40, 40));
  }

  @Test
  void providerProtocols() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    var captured = new AtomicReference<String>();
    server.createContext(
        "/",
        ex -> {
          captured.set(
              new String(
                  ex.getRequestBody().readAllBytes(),
                  java.nio.charset.StandardCharsets.ISO_8859_1));
          byte[] body = "{\"data\":[{\"b64_json\":\"YWJj\"}]}".getBytes();
          ex.sendResponseHeaders(200, body.length);
          ex.getResponseBody().write(body);
          ex.close();
        });
    server.start();
    try {
      var im = GraphicsEngine.png(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB));
      for (String id : List.of("openai", "seedream")) {
        String prefix = id.toUpperCase() + "_";
        var env =
            new MockEnvironment()
                .withProperty(prefix + "KEY", "test")
                .withProperty(prefix + "MODEL", "fixture")
                .withProperty(prefix + "URL", "http://127.0.0.1:" + server.getAddress().getPort());
        var engines = new Engines(json, env);
        assertArrayEquals("abc".getBytes(), engines.erase(id, "fixture", im, im));
        if (id.equals("openai")) assertTrue(captured.get().contains("mask.png"));
        else assertEquals(2, json.readTree(captured.get()).get("image").size());
      }
    } finally {
      server.stop(0);
    }
  }
}
