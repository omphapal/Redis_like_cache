package omcache;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;

class DashboardTest {
  private Dashboard server;
  private HttpClient client;
  private String origin, code, cookie, csrf;

  private Engine engine;

  @BeforeEach
  void start() throws Exception {
    client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    engine = new Engine(2_000_000, "noeviction", true);
    assertEquals("OK", engine.execute(new byte[][] {"SET".getBytes(UTF_8), {0}, {65, 66, 67}}));
    server =
        new Dashboard(
            0,
            op -> {
              synchronized (engine) {
                return op.apply(engine);
              }
            },
            () -> Map.of("instanceId", "test", "keys", 1),
            true,
            (host, secret) -> {
              origin = "http://" + host;
              code = secret;
            });
  }

  @AfterEach
  void stop() {
    if (server != null) server.close();
    client.close();
  }

  private HttpResponse<String> send(String route, String data, String source) throws Exception {
    var req =
        HttpRequest.newBuilder(URI.create(origin + "/api/v1/" + route))
            .timeout(Duration.ofSeconds(4));
    if (source != null) req.header("Origin", source);
    if (cookie != null) req.header("Cookie", cookie);
    if (csrf != null) req.header("X-CSRF-Token", csrf);
    if (data != null)
      req.header("Content-Type", "application/json")
          .POST(HttpRequest.BodyPublishers.ofString(data));
    return client.send(req.build(), HttpResponse.BodyHandlers.ofString());
  }

  private String login() throws Exception {
    String credentials = StudioJson.encode(Map.of("code", code));
    var res = send("session", credentials, origin);
    assertEquals(200, res.statusCode());
    var header = res.headers().firstValue("Set-Cookie").orElseThrow();
    assertTrue(header.contains("HttpOnly") && header.contains("SameSite=Strict"));
    cookie = header.split(";")[0];
    csrf = (String) StudioJson.parse(res.body()).get("csrf");
    assertNotNull(csrf);
    return credentials;
  }

  @Test
  void sessionIsolation() throws Exception {
    assertEquals(401, send("status", null, null).statusCode());
    assertEquals(401, send("session", "{\"code\":\"invalid\"}", origin).statusCode());
    assertEquals(403, send("session", "{}", null).statusCode());
    assertEquals(403, send("session", "{}", "https://example.org").statusCode());
    String credentials = login();
    assertEquals(401, send("session", credentials, origin).statusCode());
    assertEquals(200, send("status", null, null).statusCode());
    assertEquals(403, send("command", "{\"args\":[\"del\",\"k\"]}", origin).statusCode());
    assertEquals(403, send("command", "{\"args\":[\"PING\"]}", "https://example.org").statusCode());
    csrf = null;
    assertEquals(403, send("command", "{\"args\":[\"PING\"]}", origin).statusCode());
    cookie = null;
    assertEquals(401, send("metrics", null, null).statusCode());
  }

  @Test
  void readOnlyApi() throws Exception {
    login();
    var scan = send("scan", "{\"match\":\"*\",\"type\":\"string\",\"cursor\":\"0\"}", origin);
    assertEquals(200, scan.statusCode());
    assertTrue(scan.body().contains("\"key\":\"AA==\""));
    var preview = send("inspect", "{\"key\":\"AA==\",\"limit\":2}", origin);
    assertTrue(preview.body().contains("\"truncated\":true"));
    assertTrue(preview.body().contains("\"value\":\"QUI=\""));
    var echo = send("command", "{\"args\":[\"ECHO\",\"\\u0000\\\"💾\"]}", origin);
    assertEquals(200, echo.statusCode());
    assertTrue(echo.body().contains("\\u0000\\\"💾"));
    var missing = send("command", "{\"args\":[\"GET\",\"absent\"]}", origin);
    assertTrue(missing.body().contains("\"result\":null"));
    assertEquals(400, send("inspect", "{\"key\":\"\",\"limit\":1048577}", origin).statusCode());
    assertEquals(413, send("command", " ".repeat(65537), origin).statusCode());
    assertEquals(400, send("command", "{\"args\":[\"PING\"],\"args\":[]}", origin).statusCode());
    assertEquals(400, send("command", "{\"args\":[\"ECHO\",\"\\uD800\"]}", origin).statusCode());
  }

  @Test
  void rejectsForeignHost() throws Exception {
    try (var socket = new Socket("127.0.0.1", URI.create(origin).getPort())) {
      socket.setSoTimeout(4000);
      String request =
          "GET /api/v1/status HTTP/1.1\r\nHost: example.org\r\nConnection: close\r\n\r\n";
      socket.getOutputStream().write(request.getBytes(UTF_8));
      var reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), UTF_8));
      assertTrue(reader.readLine().startsWith("HTTP/1.1 403"));
    }
  }

  @Test
  void cursorContinuation() throws Exception {
    login();
    synchronized (engine) {
      for (int n = 0; n < 128; n++)
        engine.execute(new byte[][] {"SET".getBytes(UTF_8), ("key" + n).getBytes(UTF_8), {1}});
    }
    String query = "{\"match\":\"*\",\"type\":\"\",\"cursor\":\"%s\"}";
    String page = send("scan", query.formatted("0"), origin).body();
    String next = page.split("\"cursor\":\"")[1].split("\"")[0];
    assertNotEquals("0", next);
    String last = send("scan", query.formatted(next), origin).body();
    assertTrue(last.contains("\"cursor\":\"0\""));
    assertTrue(last.contains(Base64.getEncoder().encodeToString("key127".getBytes(UTF_8))));
    assertEquals(400, send("scan", query.formatted("!"), origin).statusCode());
  }

  @Test
  void liveSamples() throws Exception {
    login();
    var req =
        HttpRequest.newBuilder(URI.create(origin + "/api/v1/events"))
            .header("Cookie", cookie)
            .timeout(Duration.ofSeconds(4))
            .build();
    var res = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
    try (var reader = new BufferedReader(new InputStreamReader(res.body(), UTF_8))) {
      assertTrue(reader.readLine().startsWith("data: "));
      assertEquals("", reader.readLine());
      assertTrue(reader.readLine().contains("\"instanceId\":\"test\""));
    }
  }
}
