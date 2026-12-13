package cn.hfp;

import static cn.hfp.Studio.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;

record Layer(
    String skuId,
    Integer skuVersion,
    double x,
    double y,
    double width,
    double rotation,
    boolean flipX,
    double yaw,
    double pitch) {
  Layer(
      String id,
      Integer version,
      double x,
      double y,
      double width,
      double rotation,
      boolean flipX) {
    this(id, version, x, y, width, rotation, flipX, 0, 0);
  }

  void validate(int w, int h) {
    check(skuId != null && !skuId.isBlank() && skuId.length() <= 36, "家具编号无效");
    check(
        x >= 0
            && x <= w
            && y >= 0
            && y <= h
            && width >= w * .04
            && width <= w * 1.5
            && Math.abs(rotation) <= 360,
        "摆放位置或大小无效");
  }
}

// Layers are ordered back to front. The repair mask belongs to the room.
record Scene(List<Layer> layers, int selected, List<StrokePath> strokes) {
  static final int LIMIT = 12;

  static Scene read(ObjectMapper json, JsonNode node, String sku, Integer version) {
    check(node != null && node.isObject(), "请先放置家具");
    if (!node.has("layers")) {
      // V1 stored the single SKU and its revision in task columns.
      var layer = (com.fasterxml.jackson.databind.node.ObjectNode) node.deepCopy();
      var strokes = layer.remove("strokes");
      layer.put("skuId", sku).put("skuVersion", version);
      var scene = json.createObjectNode();
      scene.putArray("layers").add(layer);
      scene.set("strokes", strokes);
      node = scene;
    }
    var layers = node.path("layers");
    check(layers.isArray() && !layers.isEmpty() && layers.size() <= LIMIT, "每个方案可摆放 1 至 12 件家具");
    try {
      return json.convertValue(node, Scene.class);
    } catch (IllegalArgumentException e) {
      throw error(400, "方案格式无效");
    }
  }

  void validate(int w, int h) {
    check(selected >= 0 && selected < layers.size(), "选中的家具无效");
    for (var layer : layers) {
      check(layer != null, "家具不能为空");
      layer.validate(w, h);
    }
    check(strokes != null && strokes.size() <= 100, "蒙版过大，请精简笔画");
    int count = 0;
    for (var s : strokes) {
      check(
          s != null
              && s.size() >= 1
              && s.size() <= w * .25
              && s.points() != null
              && !s.points().isEmpty(),
          "画笔大小无效");
      count += s.points().size();
      check(count <= 12000, "蒙版过大，请精简笔画");
      for (var d : s.points())
        check(d != null && d.x() >= 0 && d.x() <= w && d.y() >= 0 && d.y() <= h, "蒙版越界");
    }
  }

  Scene snapshot(Store store, String tenant) {
    var saved = new ArrayList<Layer>();
    var products = new HashMap<String, Map<String, Object>>();
    for (var layer : layers) {
      var sku = products.computeIfAbsent(layer.skuId(), id -> store.product(tenant, id));
      int revision = (Integer) sku.get("revision");
      Angles.validate(Store.multi(sku), layer.yaw(), layer.pitch());
      check(layer.skuVersion() == null || layer.skuVersion() == revision, "家具版本已变化，请重新选择");
      saved.add(
          new Layer(
              layer.skuId(),
              revision,
              layer.x(),
              layer.y(),
              layer.width(),
              layer.rotation(),
              layer.flipX(),
              layer.yaw(),
              layer.pitch()));
    }
    return new Scene(saved, selected, strokes);
  }
}
