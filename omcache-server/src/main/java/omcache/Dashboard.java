package omcache;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.*;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

/** Local read-only Studio. HTTP threads never own engine state. */
public final class Dashboard implements AutoCloseable {
  private static final Set<String> READS =
      Set.of("PING", "ECHO", "GET", "TYPE", "TTL", "PTTL", "EXISTS", "STRLEN", "DBSIZE", "TIME");
  private static final Set<String> TYPES =
      Set.of("", "string", "hash", "list", "set", "zset", "limiter");
  private static final String BASE = "/api/v1/";
  private static final int MAX_BODY = 65536;
  private static final SecureRandom RANDOM = new SecureRandom();

  private final HttpServer server;
  private final ExecutorService workers =
      new ThreadPoolExecutor(
          10,
          10,
          30,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(32),
          Thread.ofPlatform().daemon().name("studio-", 0).factory());
  private final Semaphore streams = new Semaphore(4);
  private final Semaphore queries = new Semaphore(4);
  private final AtomicBoolean claimed = new AtomicBoolean();
  private final String code = token(12);
  private final String csrf = token(24);
  private final String host;
  private final String cookie;
  private final boolean diagnostics;
  private final Function<Function<Engine, Object>, Object> submit;
  private final Supplier<Map<String, Object>> metrics;
  private volatile boolean closed;

  public Dashboard(
      int port,
      Function<Function<Engine, Object>, Object> submit,
      Supplier<Map<String, Object>> metrics,
      boolean diagnostics)
      throws IOException {
    this(
        port,
        submit,
        metrics,
        diagnostics,
        (address, secret) -> {
          System.out.println("Studio: http://" + address + "/");
          System.out.println("Studio code: " + secret);
        });
  }

  Dashboard(
      int port,
      Function<Function<Engine, Object>, Object> submit,
      Supplier<Map<String, Object>> metrics,
      boolean diagnostics,
      BiConsumer<String, String> startup)
      throws IOException {
    this.submit = submit;
    this.metrics = metrics;
    this.diagnostics = diagnostics;
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 32);
    int bound = server.getAddress().getPort();
    host = "127.0.0.1:" + bound;
    cookie = "omstudio" + bound + "=" + token(32);
    server.createContext("/", this::handle);
    server.setExecutor(workers);
    server.start();
    startup.accept(host, code);
  }

  @Override
  public void close() {
    closed = true;
    server.stop(0);
    workers.shutdownNow();
  }

  private static String token(int count) {
    byte[] b = new byte[count];
    RANDOM.nextBytes(b);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  private static boolean same(String expected, String value) {
    return value != null && MessageDigest.isEqual(expected.getBytes(UTF_8), value.getBytes(UTF_8));
  }

  private static String header(Headers headers, String name) {
    List<String> values = headers.get(name);
    if (values == null) return null;
    if (values.size() != 1) throw new IllegalArgumentException();
    return values.getFirst();
  }

  private static final class Problem extends RuntimeException {
    final int status;
    final String code;

    Problem(int status, String code, String message) {
      super(message);
      this.status = status;
      this.code = code;
    }
  }

  private void handle(HttpExchange x) throws IOException {
    try (x) {
      Headers out = x.getResponseHeaders();
      out.set("Cache-Control", "no-store");
      out.set("X-Content-Type-Options", "nosniff");
      out.set("Referrer-Policy", "no-referrer");
      out.set("Cross-Origin-Resource-Policy", "same-origin");
      out.set(
          "Content-Security-Policy",
          "default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none';"
              + " form-action 'none'; style-src 'self' 'unsafe-inline'; img-src 'self' data:");
      String requestId = UUID.randomUUID().toString();
      out.set("X-Request-Id", requestId);
      try {
        Headers headers = x.getRequestHeaders();
        String method = x.getRequestMethod();
        String path = x.getRequestURI().getRawPath();
        String origin = header(headers, "Origin");
        String site = header(headers, "Sec-Fetch-Site");
        if (!host.equals(header(headers, "Host"))
            || ((origin != null || "POST".equals(method)) && !("http://" + host).equals(origin))
            || (site != null && !site.equals("same-origin") && !site.equals("none"))) {
          throw new Problem(403, "ORIGIN", "Use the local Studio address printed by the server.");
        }
        if (x.getRequestURI().isAbsolute() || x.getRequestURI().getRawQuery() != null)
          throw new IllegalArgumentException();
        if (!path.startsWith(BASE)) {
          requireMethod(method, "GET");
          asset(x, path);
          return;
        }
        String route = path.substring(BASE.length());
        if (route.equals("session")) {
          requireMethod(method, "POST");
          String offered = string(body(x), "code");
          if (!same(code, offered) || !claimed.compareAndSet(false, true))
            throw new Problem(401, "LOGIN", "Incorrect or already used Studio code.");
          out.set("Set-Cookie", cookie + "; Path=" + BASE + "; HttpOnly; SameSite=Strict");
          reply(x, requestId, 200, Map.of("csrf", csrf));
          return;
        }
        String cookies = header(headers, "Cookie");
        if (!claimed.get()
            || cookies == null
            || Arrays.stream(cookies.split(";")).noneMatch(s -> same(cookie, s.strip())))
          throw new Problem(401, "SESSION", "Enter the one-time Studio code.");
        switch (route) {
          case "status", "metrics", "events" -> {
            requireMethod(method, "GET");
            if (route.equals("events")) events(x, requestId);
            else {
              var data = new LinkedHashMap<>(metrics.get());
              if (route.equals("status")) {
                data.put("db", 0);
                data.put("permission", "read-only");
                data.put("diagnostics", diagnostics);
                data.put("csrf", csrf);
              }
              reply(x, requestId, 200, data);
            }
          }
          case "inspect", "scan", "command" -> {
            requireMethod(method, "POST");
            if (!same(csrf, header(headers, "X-CSRF-Token")))
              throw new Problem(403, "CSRF", "Invalid session token. Reload Studio.");
            if (!queries.tryAcquire()) throw busy();
            try {
              var json = body(x);
              var result =
                  switch (route) {
                    case "inspect" -> inspect(json);
                    case "scan" -> scan(json);
                    default -> command(json);
                  };
              reply(x, requestId, 200, result);
            } finally {
              queries.release();
            }
          }
          default -> throw missing();
        }
      } catch (Problem p) {
        fail(x, requestId, p);
      } catch (IllegalArgumentException | CharacterCodingException invalid) {
        fail(x, requestId, new Problem(400, "REQUEST", "Invalid request parameters."));
      } catch (RuntimeException unavailable) {
        fail(x, requestId, busy());
      }
    }
  }

  private static Problem busy() {
    return new Problem(503, "BUSY", "Server unavailable. Retry shortly.");
  }

  private static Problem missing() {
    return new Problem(404, "MISSING", "Resource not found.");
  }

  private static void requireMethod(String method, String allowed) {
    if (!method.equals(allowed)) throw new Problem(405, "METHOD", "Expected " + allowed + ".");
  }

  private void fail(HttpExchange x, String requestId, Problem p) throws IOException {
    if (x.getResponseCode() == -1)
      reply(x, requestId, p.status, Map.of("error", p.getMessage(), "code", p.code));
  }

  private static Map<String, Object> body(HttpExchange x) throws IOException {
    String type = header(x.getRequestHeaders(), "Content-Type");
    if (type == null || !type.split(";", 2)[0].strip().equalsIgnoreCase("application/json"))
      throw new Problem(415, "CONTENT_TYPE", "Send application/json.");
    byte[] data = x.getRequestBody().readNBytes(MAX_BODY + 1);
    if (data.length > MAX_BODY) throw new Problem(413, "SIZE", "Request exceeds 64 KiB.");
    return StudioJson.parse(UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString());
  }

  private static String string(Map<String, Object> json, String key) {
    if (!(json.get(key) instanceof String value)) throw new IllegalArgumentException();
    return value;
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> inspect(Map<String, Object> json) {
    byte[] key = Base64.getDecoder().decode(string(json, "key"));
    if (key.length > 16384
        || !(json.getOrDefault("limit", 4096L) instanceof Long limit)
        || limit < 1
        || limit > 1048576) throw new IllegalArgumentException();
    return (Map<String, Object>) submit.apply(engine -> engine.inspect(key, limit.intValue()));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> scan(Map<String, Object> json) {
    String cursor = string(json, "cursor");
    String type = string(json, "type");
    String match = string(json, "match");
    if (!TYPES.contains(type) || cursor.length() > 128 || match.getBytes(UTF_8).length > 16384)
      throw new IllegalArgumentException();
    // Keep Studio continuation tokens independent of RESP's numeric cursor.
    String position =
        cursor.equals("0") ? cursor : new String(Base64.getUrlDecoder().decode(cursor), UTF_8);
    if (!position.matches("[0-9]{1,19}")) throw new IllegalArgumentException();
    var args = new ArrayList<>(List.of("SCAN", position, "MATCH", match, "COUNT", "128"));
    if (!type.isEmpty()) args.addAll(List.of("TYPE", type));
    byte[][] command = arguments(args);
    Object result =
        submit.apply(
            engine -> {
              Object raw = engine.execute(command);
              if (!(raw instanceof Object[] page)) return raw;
              byte[] next = (byte[]) page[0];
              String token =
                  next.length == 1 && next[0] == '0'
                      ? "0"
                      : Base64.getUrlEncoder().withoutPadding().encodeToString(next);
              return Map.of("rows", engine.scanRows(page), "cursor", token);
            });
    check(result);
    return (Map<String, Object>) result;
  }

  private static byte[][] arguments(List<?> args) {
    return args.stream().map(v -> ((String) v).getBytes(UTF_8)).toArray(byte[][]::new);
  }

  private static void check(Object result) {
    if (result instanceof Resp.Error e) throw new Problem(400, "COMMAND", e.message());
  }

  private Map<String, Object> command(Map<String, Object> json) {
    if (!(json.get("args") instanceof List<?> args) || args.isEmpty())
      throw new IllegalArgumentException();
    String name = ((String) args.getFirst()).toUpperCase(Locale.ROOT);
    if (!READS.contains(name))
      throw new Problem(403, "FORBIDDEN", "Command unavailable in the read-only console.");
    byte[][] command = arguments(args);
    long start = System.nanoTime();
    Object result = submit.apply(engine -> engine.execute(command));
    double elapsed = (System.nanoTime() - start) / 1_000_000.0;
    check(result);
    if (result instanceof byte[] data && data.length > MAX_BODY)
      throw new Problem(413, "PREVIEW", "Use the inspector for values over 64 KiB.");
    String kind =
        switch (result) {
          case null -> "null";
          case byte[] data -> "bulk";
          case Number number -> "integer";
          case Object[] array -> "array";
          default -> "simple";
        };
    var response = new LinkedHashMap<String, Object>();
    response.put("kind", kind);
    response.put("result", result);
    response.put("elapsed", elapsed);
    return response;
  }

  private String envelope(String requestId, Map<String, Object> data) {
    var fields = new LinkedHashMap<>(data);
    fields.put("requestId", requestId);
    fields.putIfAbsent("instanceId", metrics.get().get("instanceId"));
    fields.putIfAbsent("at", System.currentTimeMillis());
    return StudioJson.encode(fields);
  }

  private void reply(HttpExchange x, String requestId, int status, Map<String, Object> data)
      throws IOException {
    byte[] bytes = envelope(requestId, data).getBytes(UTF_8);
    x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    x.sendResponseHeaders(status, bytes.length);
    x.getResponseBody().write(bytes);
  }

  // No queue of historical samples. A slow listener can only hold its own worker.
  private void events(HttpExchange x, String requestId) throws IOException {
    if (!streams.tryAcquire()) throw busy();
    try {
      x.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
      x.sendResponseHeaders(200, 0);
      var out = x.getResponseBody();
      while (!closed) {
        out.write(("data: " + envelope(requestId, metrics.get()) + "\n\n").getBytes(UTF_8));
        out.flush();
        Thread.sleep(1000);
      }
    } catch (InterruptedException stop) {
      Thread.currentThread().interrupt();
    } finally {
      streams.release();
    }
  }

  private static void asset(HttpExchange x, String path) throws IOException {
    if (path.equals("/")) path = "/index.html";
    if (!path.matches(
        "/(?:index\\.html|(?:assets/)?[A-Za-z0-9_-]+\\.(?:js|css|woff2|svg|png|ico))"))
      throw missing();
    String mime =
        switch (path.substring(path.lastIndexOf('.') + 1)) {
          case "js" -> "text/javascript; charset=utf-8";
          case "css" -> "text/css; charset=utf-8";
          case "svg" -> "image/svg+xml";
          case "png" -> "image/png";
          case "ico" -> "image/x-icon";
          case "woff2" -> "font/woff2";
          default -> "text/html; charset=utf-8";
        };
    try (var file = Dashboard.class.getResourceAsStream("/studio" + path)) {
      if (file == null) throw missing();
      x.getResponseHeaders().set("Content-Type", mime);
      x.sendResponseHeaders(200, 0);
      file.transferTo(x.getResponseBody());
    }
  }
}
