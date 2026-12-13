package cn.hfp;

import static cn.hfp.Studio.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

record Design(
    String projectId,
    String roomId,
    String skuId,
    String roomImageId,
    JsonNode placement,
    String provider,
    String requestKey) {}

record Retry(String requestKey) {}

record Review(boolean approve, String note) {}

@RestController
@RequestMapping("/api/v1/ai-renders")
public class Tasks {
  final Store store;
  final ObjectMapper json;

  @Value("${studio.limit}")
  int limit;

  @Value("${studio.project-limit}")
  int projectLimit;

  Tasks(Store store, ObjectMapper json) {
    this.store = store;
    this.json = json;
  }

  @GetMapping
  List<Map<String, Object>> list(@SessionAttribute User user, @RequestParam String roomId) {
    store.room(user, roomId);
    return store
        .db()
        .queryForList(
            "select * from ai_render_task where room_id=? and tenant=? order by created_at desc",
            roomId,
            user.tenant());
  }

  @GetMapping("/{key}")
  Map<String, Object> get(@SessionAttribute User user, @PathVariable String key) {
    var task =
        store.one("select * from ai_render_task where id=? and tenant=?", key, user.tenant());
    store.room(user, (String) task.get("room_id"));
    return task;
  }

  @GetMapping("/{key}/result")
  org.springframework.http.ResponseEntity<byte[]> result(
      @SessionAttribute User user, @PathVariable String key) {
    var task = get(user, key);
    check(task.get("output_asset") != null, "暂无成图");
    return store.read(user, (String) task.get("output_asset"));
  }

  @PostMapping
  @Transactional
  public Map<String, Object> generate(@SessionAttribute User user, @RequestBody Design design)
      throws Exception {
    return submit(user, design, false, null, 0);
  }

  @PostMapping("/draft")
  @Transactional
  public Map<String, Object> draft(@SessionAttribute User user, @RequestBody Design design)
      throws Exception {
    return submit(user, design, true, null, 0);
  }

  @PostMapping("/{key}/retry")
  @Transactional
  public Map<String, Object> retry(
      @SessionAttribute User user, @PathVariable String key, @RequestBody Retry retry)
      throws Exception {
    var r = get(user, key);
    check(
        List.of("SUCCEEDED", "APPROVED", "REJECTED", "FAILED", "PENDING").contains(r.get("status")),
        "任务状态不支持重试");
    var p = json.readTree((String) r.get("placement_json"));
    return submit(
        user,
        new Design(
            (String) r.get("project_id"),
            (String) r.get("room_id"),
            (String) r.get("sku_id"),
            (String) r.get("photo"),
            p,
            (String) r.get("provider"),
            retry.requestKey()),
        false,
        key,
        (int) r.get("retry_count") + 1);
  }

  Map<String, Object> submit(User u, Design d, boolean draft, String parent, int retries)
      throws Exception {
    String tenant = u.tenant(), key = field(d.requestKey(), 80);
    store.one("select tenant from quota_lock where tenant=? for update", tenant);
    var previous =
        store
            .db()
            .queryForList(
                "select * from ai_render_task where tenant=? and created_by=? and request_key=?",
                tenant,
                u.name(),
                key);
    if (!previous.isEmpty()) return previous.getFirst();
    var r = store.room(u, d.roomId());
    check(
        r.get("project_id").equals(d.projectId())
            && d.roomImageId() != null
            && d.roomImageId().equals(r.get("photo")),
        "房间底图已变化，请刷新");
    var p = Scene.read(json, d.placement(), d.skuId(), null);
    var photo = GraphicsEngine.decode(store.bytes(tenant, d.roomImageId()));
    p.validate(photo.getWidth(), photo.getHeight());
    p = p.snapshot(store, tenant);
    var selected = p.layers().get(p.selected());
    var engine = store.engines().find(d.provider());
    if (!draft) {
      check(p.strokes().isEmpty() == d.provider().equals("local"), "AI 修复需要涂抹旧家具，本地合成请先清空蒙版");
      long today =
          LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
      var n =
          store.one(
              "select count(*) as total,sum(case when project_id=? then 1 else 0 end) as"
                  + " project_total from ai_render_task where tenant=? and created_at>=? and"
                  + " status<>'DRAFT'",
              d.projectId(),
              tenant,
              today);
      if (((Number) n.get("total")).intValue() >= limit
          || n.get("project_total") instanceof Number num && num.intValue() >= projectLimit)
        throw error(429, "已达到企业或项目今日生成上限");
      if (!store
          .db()
          .queryForList(
              "select id from ai_render_task where room_id=? and status in ('QUEUED','PROCESSING')",
              d.roomId())
          .isEmpty()) throw error(409, "该房间有任务正在生成，请稍候");
    }
    String task = id();
    store
        .db()
        .update(
            """
insert into ai_render_task(id,tenant,project_id,room_id,sku_id,sku_version,photo,placement_json,provider,
model_name,prompt_version,status,created_by,created_at,estimated_cost,retry_count,parent_id,request_key)
values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
""",
            task,
            tenant,
            d.projectId(),
            d.roomId(),
            selected.skuId(),
            selected.skuVersion(),
            d.roomImageId(),
            json.writeValueAsString(p),
            engine.id(),
            engine.model(),
            "erase-v1",
            draft ? "DRAFT" : "QUEUED",
            u.name(),
            System.currentTimeMillis(),
            draft ? null : engine.cost(),
            retries,
            parent,
            key);
    store
        .db()
        .update(
            "update room set draft=? where id=? and photo=?", task, d.roomId(), d.roomImageId());
    return get(u, task);
  }

  @PostMapping("/{key}/confirm")
  @Transactional
  public void confirm(@SessionAttribute User user, @PathVariable String key) {
    var t = get(user, key);
    check(t.get("created_by").equals(user.name()), "只能提交自己的版本");
    check(t.get("photo").equals(store.room(user, (String) t.get("room_id")).get("photo")), "底图已变更");
    check(
        store
                .db()
                .update(
                    "update ai_render_task set status='PENDING' where id=? and status='SUCCEEDED'",
                    key)
            == 1,
        "当前状态不可提交");
  }

  @PostMapping("/{key}/review")
  @Transactional
  public void review(
      @SessionAttribute User user, @PathVariable String key, @RequestBody Review decision) {
    if (!user.manager()) throw error(403, "仅设计主管可审核");
    var t = get(user, key);
    check(!user.name().equals(t.get("created_by")), "不能审核自己的版本");
    String note = decision.note() == null ? "" : decision.note().trim();
    check(note.length() <= 300 && (decision.approve() || !note.isBlank()), "请填写退回原因，最多 300 字");
    check(
        store
                .db()
                .update(
                    "update ai_render_task set status=?,reviewer=?,note=?,reviewed_at=? where id=?"
                        + " and status='PENDING'",
                    decision.approve() ? "APPROVED" : "REJECTED",
                    user.name(),
                    note,
                    System.currentTimeMillis(),
                    key)
            == 1,
        "该版本不在待审状态");
    if (decision.approve())
      check(
          store
                  .db()
                  .update(
                      "update room set adopted=? where id=? and photo=?",
                      key,
                      t.get("room_id"),
                      t.get("photo"))
              == 1,
          "底图已变更，请退回该版");
  }
}

@Component
class Worker {
  final Store store;
  final ObjectMapper json;

  Worker(Store store, ObjectMapper json) {
    this.store = store;
    this.json = json;
  }

  @jakarta.annotation.PostConstruct
  void recover() {
    store
        .db()
        .update(
            "update ai_render_task set status='UNKNOWN',note='任务中断，需核对供应商记录后再操作' where"
                + " status='PROCESSING'");
  }

  @Scheduled(fixedDelay = 600)
  void work() {
    var jobs =
        store
            .db()
            .queryForList(
                "select * from ai_render_task where status='QUEUED' order by created_at limit 1");
    if (jobs.isEmpty()) return;
    var job = jobs.getFirst();
    String key = (String) job.get("id"),
        tenant = (String) job.get("tenant"),
        provider = (String) job.get("provider");
    if (store
            .db()
            .update(
                "update ai_render_task set status='PROCESSING' where id=? and status='QUEUED'", key)
        != 1) return;
    long start = System.currentTimeMillis();
    boolean ai = !provider.equals("local");
    try {
      var p =
          Scene.read(
              json,
              json.readTree((String) job.get("placement_json")),
              (String) job.get("sku_id"),
              (Integer) job.get("sku_version"));
      var room = GraphicsEngine.decode(store.bytes(tenant, (String) job.get("photo")));
      var products = new ArrayList<Map<String, Object>>();
      for (var layer : p.layers()) {
        var sku = store.product(tenant, layer.skuId());
        check(sku.get("revision").equals(layer.skuVersion()), "家具版本已变化");
        Angles.validate(Store.multi(sku), layer.yaw(), layer.pitch());
        products.add(sku);
      }
      if (ai) {
        var mask = GraphicsEngine.mask(room.getWidth(), room.getHeight(), p);
        byte[] edited =
            store
                .engines()
                .erase(
                    provider,
                    (String) job.get("model_name"),
                    GraphicsEngine.png(room),
                    GraphicsEngine.png(mask));
        GraphicsEngine.repair(room, GraphicsEngine.decode(edited), mask);
      }
      for (int i = 0; i < products.size(); i++) {
        var layer = p.layers().get(i);
        var product = store.view(tenant, products.get(i), layer.yaw(), layer.pitch());
        GraphicsEngine.compose(room, product, layer);
      }
      GraphicsEngine.label(room, ai);
      String out =
          store.asset(tenant, (String) job.get("room_id"), "image/png", GraphicsEngine.png(room));
      store
          .db()
          .update(
              "update ai_render_task set status='SUCCEEDED',output_asset=?,duration_ms=? where"
                  + " id=?",
              out,
              System.currentTimeMillis() - start,
              key);
    } catch (Exception e) {
      boolean unknown = ai && e instanceof java.io.IOException;
      store
          .db()
          .update(
              "update ai_render_task set status=?,note=?,duration_ms=? where id=?",
              unknown ? "UNKNOWN" : "FAILED",
              unknown ? "请求中断，结果未知，请先核对供应商账单" : "处理失败，请检查素材或模型配置",
              System.currentTimeMillis() - start,
              key);
    }
  }
}
