package cn.hfp;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.math.BigDecimal;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

record Engine(String id, String model, BigDecimal cost) {}

@Component
class Engines {
  final ObjectMapper json;
  final Environment env;
  final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  static final String PROMPT =
      "Remove only the old furniture in the marked region. Reconstruct the floor and wall, matching"
          + " the original room, perspective and light. Keep all other objects and the exact"
          + " framing unchanged. Leave this area empty. Do not add furniture, graphics or text.";

  Engines(ObjectMapper json, Environment env) {
    this.json = json;
    this.env = env;
  }

  String cfg(String id, String prop) {
    return env.getProperty(id.toUpperCase(Locale.ROOT) + "_" + prop, "");
  }

  List<Engine> available() {
    List<Engine> out = new ArrayList<>();
    out.add(new Engine("local", "composite-v1", BigDecimal.ZERO));
    for (String id : List.of("openai", "seedream")) {
      if (!cfg(id, "KEY").isBlank() && !cfg(id, "MODEL").isBlank()) {
        String cost = cfg(id, "COST_CNY");
        out.add(new Engine(id, cfg(id, "MODEL"), cost.isBlank() ? null : new BigDecimal(cost)));
      }
    }
    return out;
  }

  Engine find(String id) {
    return available().stream()
        .filter(e -> e.id().equals(id))
        .findFirst()
        .orElseThrow(() -> Studio.error(400, "该引擎未配置"));
  }

  byte[] erase(String id, String model, byte[] room, byte[] mask) throws Exception {
    if (!find(id).model().equals(model)) throw new IllegalStateException();
    var request =
        HttpRequest.newBuilder()
            .timeout(Duration.ofSeconds(120))
            .header("Authorization", "Bearer " + cfg(id, "KEY"));
    var url = cfg(id, "URL");
    if (id.equals("openai")) {
      String b = "hfp" + UUID.randomUUID();
      var body = new ByteArrayOutputStream();
      for (var f : Map.of("model", model, "prompt", PROMPT, "n", "1").entrySet()) {
        body.write(
            ("--"
                    + b
                    + "\r\nContent-Disposition: form-data; name=\""
                    + f.getKey()
                    + "\"\r\n\r\n"
                    + f.getValue()
                    + "\r\n")
                .getBytes(StandardCharsets.UTF_8));
      }
      for (String key : List.of("image", "mask")) {
        body.write(
            ("--"
                    + b
                    + "\r\nContent-Disposition: form-data; name=\""
                    + key
                    + "\"; filename=\""
                    + key
                    + ".png\"\r\nContent-Type: image/png\r\n\r\n")
                .getBytes());
        body.write(key.equals("image") ? room : mask);
        body.write("\r\n".getBytes());
      }
      body.write(("--" + b + "--\r\n").getBytes());
      request
          .uri(URI.create(url.isBlank() ? "https://api.openai.com/v1/images/edits" : url))
          .header("Content-Type", "multipart/form-data; boundary=" + b)
          .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
    } else {
      var key = GraphicsEngine.decode(mask);
      var g = key.createGraphics();
      g.setComposite(java.awt.AlphaComposite.DstOver);
      g.setColor(java.awt.Color.BLACK);
      g.fillRect(0, 0, key.getWidth(), key.getHeight());
      g.dispose();
      var images = List.of(data(room), data(GraphicsEngine.png(key)));
      var body =
          Map.of(
              "model",
              model,
              "image",
              images,
              "prompt",
              "Image 1 is the room. Black pixels in image 2 mark the editable area. " + PROMPT,
              "response_format",
              "b64_json",
              "size",
              "2K",
              "watermark",
              true);
      request
          .uri(
              URI.create(
                  url.isBlank()
                      ? "https://ark.cn-beijing.volces.com/api/v3/images/generations"
                      : url))
          .header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
    }
    var res = client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() != 200) throw new IllegalStateException("provider " + res.statusCode());
    String encoded = json.readTree(res.body()).path("data").path(0).path("b64_json").asText();
    if (encoded.isBlank()) throw new IllegalStateException("未收到成图");
    return Base64.getDecoder().decode(encoded);
  }

  String data(byte[] b) {
    return "data:image/png;base64," + Base64.getEncoder().encodeToString(b);
  }
}
