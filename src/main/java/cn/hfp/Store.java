package cn.hfp;

import static cn.hfp.Studio.*;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

record Space(String projectId, String building, String project, String room) {}

record Product(String title, String code, String category, String spec) {}

@RestController
@RequestMapping("/api/v1")
public class Store {
  final JdbcTemplate db;
  final Engines engines;

  JdbcTemplate db() {
    return db;
  }

  Engines engines() {
    return engines;
  }

  @Value("${studio.demo}")
  boolean demo;

  @Value("${studio.download}")
  String downloads;

  Store(JdbcTemplate db, Engines engines) {
    this.db = db;
    this.engines = engines;
  }

  Map<String, Object> one(String sql, Object... args) {
    return db.queryForList(sql, args).stream()
        .findFirst()
        .orElseThrow(() -> error(404, "内容不存在或无权访问"));
  }

  Map<String, Object> room(User u, String rid) {
    return one(
        "select r.* from room r join project p on p.id=r.project_id where r.id=? and p.tenant=? and"
            + " (p.owner=? or ?=true)",
        rid,
        u.tenant(),
        u.name(),
        u.manager());
  }

  String asset(String tenant, String rid, String mime, byte[] data) {
    String key = id();
    db.update("insert into asset values(?,?,?,?,?)", key, tenant, rid, mime, data);
    return key;
  }

  byte[] bytes(String tenant, String aid) {
    return db.queryForObject(
        "select pixels from asset where id=? and tenant=?", byte[].class, aid, tenant);
  }

  @GetMapping("/assets/{aid}")
  ResponseEntity<byte[]> read(@SessionAttribute User user, @PathVariable String aid) {
    var info = one("select room,mime from asset where id=? and tenant=?", aid, user.tenant());
    if (info.get("room") != null) room(user, (String) info.get("room"));
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType((String) info.get("mime")))
        .body(bytes(user.tenant(), aid));
  }

  @GetMapping("/downloads/{name}")
  ResponseEntity<Resource> release(@PathVariable String name) {
    if (downloads.isBlank() || !Set.of("studio.jar", "source.zip", "README.md").contains(name))
      throw error(404, "未配置下载");
    return ResponseEntity.ok()
        .header("Content-Disposition", "attachment; filename=" + name)
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .body(new FileSystemResource(Path.of(downloads, name)));
  }

  @PostMapping("/rooms")
  @Transactional
  public String create(@SessionAttribute User user, @RequestBody Space space) {
    String pid = space.projectId(), rid = id();
    if (pid == null || pid.isBlank()) {
      pid = id();
      db.update(
          "insert into project values(?,?,?,?,?)",
          pid,
          user.tenant(),
          field(space.building(), 100),
          field(space.project(), 80),
          user.name());
    } else
      one(
          "select id from project where id=? and tenant=? and (owner=? or ?=true)",
          pid,
          user.tenant(),
          user.name(),
          user.manager());
    db.update(
        "insert into room(id,project_id,title) values(?,?,?)", rid, pid, field(space.room(), 50));
    return rid;
  }

  @PostMapping("/rooms/{rid}/photo")
  @Transactional
  public Map<String, String> photo(
      @SessionAttribute User user, @PathVariable String rid, @RequestParam MultipartFile file)
      throws IOException {
    room(user, rid);
    var im = GraphicsEngine.decode(file.getBytes());
    String aid = asset(user.tenant(), rid, "image/png", GraphicsEngine.png(im));
    db.update("update room set photo=?,draft=null,adopted=null where id=?", aid, rid);
    return Map.of("id", aid);
  }

  @PostMapping("/products")
  @Transactional
  public String upload(
      @SessionAttribute User user,
      @RequestParam MultipartFile file,
      @RequestParam(defaultValue = "false") boolean cutout,
      @ModelAttribute Product product)
      throws IOException {
    var im = GraphicsEngine.decode(file.getBytes());
    if (cutout) im = WhiteBackground.remove(im);
    check(im.getColorModel().hasAlpha(), "请使用透明底 PNG 商品图");
    boolean clear = false, solid = false;
    for (int y = 0; y < im.getHeight(); y++)
      for (int x = 0; x < im.getWidth(); x++) {
        int a = im.getRGB(x, y) >>> 24;
        clear |= a < 10;
        solid |= a > 200;
      }
    check(clear && solid, "请使用包含透明背景及商品主体的 PNG");
    String code = field(product.code(), 40);
    check(
        db.queryForList("select id from product where tenant=? and code=?", user.tenant(), code)
            .isEmpty(),
        "SKU 编号已存在");
    return addProduct(
        user.tenant(),
        code,
        field(product.title(), 80),
        field(product.category(), 30),
        field(product.spec(), 100),
        GraphicsEngine.png(im));
  }

  String addProduct(
      String tenant, String code, String title, String category, String spec, byte[] pixels) {
    String key = id();
    db.update(
        "insert into product(id,tenant,code,title,category,spec,image) values(?,?,?,?,?,?,?)",
        key,
        tenant,
        code,
        title,
        category,
        spec,
        asset(tenant, null, "image/png", pixels));
    return key;
  }

  byte[] sample(String name) throws IOException {
    return new ClassPathResource("demo/" + name).getContentAsByteArray();
  }

  void initialize(User u) throws IOException {
    var tenant = u.tenant();
    var designer =
        Auth.samples.stream()
            .filter(x -> !x.manager() && x.tenant().equals(tenant))
            .findFirst()
            .orElseThrow();
    String rid = create(designer, new Space(null, "云栖花园 3 栋 1201", "云栖花园 · 现代原木", "客厅"));
    db.update(
        "update room set photo=? where id=?",
        asset(tenant, rid, "image/jpeg", sample("room.jpg")),
        rid);
    String[] items = {
      "SFA-001 云朵三人沙发 沙发 奶油白｜羊羔绒｜220×96×78cm",
      "SFA-002 复古真皮沙发 沙发 焦糖棕｜牛皮｜216×92×80cm",
      "CHR-001 森野休闲椅 单椅 橄榄绿｜丝绒｜86×81×76cm",
      "CHR-002 暖绒扶手椅 单椅 象牙白｜羊羔绒｜78×80×76cm",
      "TBL-001 岩屿圆茶几 茶几 胡桃色｜实木｜90×90×36cm",
      "CAB-001 格栅边柜 边柜 胡桃色｜实木｜160×45×72cm"
    };
    for (int i = 0; i < items.length; i++) {
      String[] a = items[i].split(" ");
      addProduct(tenant, a[0], a[1], a[2], a[3], sample(i + ".png"));
    }
  }

  @GetMapping("/workspace")
  @Transactional(rollbackFor = Exception.class)
  public synchronized Map<String, Object> list(@SessionAttribute User user) throws IOException {
    if (db.queryForList("select tenant from quota_lock where tenant=?", user.tenant()).isEmpty()) {
      if (demo) initialize(user);
      db.update("insert into quota_lock values(?)", user.tenant());
    }
    return Map.of(
        "rooms",
        db.queryForList(
            "select r.*,p.building,p.title as project,p.owner from room r join project p on"
                + " r.project_id=p.id where p.tenant=? and (p.owner=? or ?=true) order by"
                + " p.title,r.title",
            user.tenant(),
            user.name(),
            user.manager()),
        "products",
        db.queryForList(
            "select * from product where tenant=? order by case category when '沙发' then 1 when '单椅'"
                + " then 2 when '茶几' then 3 else 4 end,code",
            user.tenant()),
        "engines",
        engines.available(),
        "downloads",
        !downloads.isBlank());
  }
}
