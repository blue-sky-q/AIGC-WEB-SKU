package cn.hfp;

import jakarta.servlet.http.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;

@SpringBootApplication
@EnableScheduling
public class Studio {
  public static void main(String[] args) {
    SpringApplication.run(Studio.class, args);
  }

  static ResponseStatusException error(int code, String msg) {
    return new ResponseStatusException(HttpStatus.valueOf(code), msg);
  }

  static void check(boolean ok, String msg) {
    if (!ok) throw error(400, msg);
  }

  static String id() {
    return UUID.randomUUID().toString();
  }

  static String field(String s, int n) {
    check(s != null && !s.isBlank() && s.length() <= n, "请检查必填项和字数");
    return s.trim();
  }
}

record User(String tenant, String name, boolean manager) {}

record Login(String tenant, String name, String password) {}

@RestController
class Auth implements WebMvcConfigurer {
  @Value("${studio.demo}")
  boolean demo;

  @Value("${studio.accounts}")
  String accounts;

  static final User DESIGNER = new User("栖居设计", "林悦", false);
  static final List<User> samples =
      List.of(
          DESIGNER,
          new User("栖居设计", "陈远", true),
          new User("木禾空间", "苏沐", false),
          new User("木禾空间", "周岚", true));
  final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry
        .addInterceptor(
            new HandlerInterceptor() {
              public boolean preHandle(
                  HttpServletRequest req, HttpServletResponse res, Object handler) {
                res.setHeader("Cache-Control", "private, no-store");
                res.setHeader("X-Content-Type-Options", "nosniff");
                if (!"GET".equals(req.getMethod()) && !"studio".equals(req.getHeader("X-Studio")))
                  throw Studio.error(403, "无效请求");
                if (!req.getServletPath().equals("/api/v1/session")
                    && req.getSession().getAttribute("user") == null)
                  throw Studio.error(401, "请重新登录");
                return true;
              }
            })
        .addPathPatterns("/api/**");
  }

  @GetMapping("/api/v1/session")
  Map<String, Object> current(HttpSession session) {
    if (demo && session.getAttribute("user") == null) session.setAttribute("user", DESIGNER);
    return Map.of(
        "users",
        demo ? samples : List.of(),
        "user",
        Optional.ofNullable(session.getAttribute("user")));
  }

  @PostMapping("/api/v1/session")
  User login(HttpServletRequest request, @RequestBody Login login) {
    User found = null;
    if (demo)
      found =
          samples.stream()
              .filter(u -> u.name().equals(login.name()) && u.tenant().equals(login.tenant()))
              .findFirst()
              .orElse(null);
    else
      for (String entry : accounts.split(";")) {
        var a = entry.split(",", 4);
        if (a.length == 4
            && a[0].equals(login.tenant())
            && a[1].equals(login.name())
            && login.password() != null
            && bcrypt.matches(login.password(), a[3]))
          found = new User(a[0], a[1], a[2].equals("manager"));
      }
    if (found == null) throw Studio.error(401, "企业、用户名或密码不正确");
    request.getSession().setAttribute("user", found);
    request.changeSessionId();
    return found;
  }

  @DeleteMapping("/api/v1/session")
  void logout(HttpSession session) {
    session.invalidate();
  }
}

@RestControllerAdvice
class Errors {
  @ExceptionHandler(ResponseStatusException.class)
  org.springframework.http.ResponseEntity<?> error(ResponseStatusException e) {
    return org.springframework.http.ResponseEntity.status(e.getStatusCode())
        .body(Map.of("message", e.getReason()));
  }
}
