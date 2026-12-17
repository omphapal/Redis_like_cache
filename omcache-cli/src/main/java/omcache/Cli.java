package omcache;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

public final class Cli {
  private static final String HELP =
      """
      omcache-cli [--host HOST] [--port PORT] [--tls] [--json] [--auth] [command args...]
      --auth reads OMCACHE_PASSWORD and optional OMCACHE_USER from the environment
      Use quotes for spaces. A trailing backslash continues a line.
      :history shows recent command names only. :complete PREFIX suggests commands.
      :export KEY PATH saves a new binary file. :import KEY PATH uses SET NX.
      :reconnect opens a fresh session. :quit exits. :help prints this page.
      """;
  private static final String COMMANDS =
      "PING ECHO SET GET DEL TYPE EXISTS INCR DECR SCAN TTL PTTL DBSIZE EXPIRE PERSIST APPEND MSET"
          + " MGET HSET HGET LPUSH LRANGE SADD SMEMBERS ZADD ZRANGE MULTI EXEC DISCARD WATCH"
          + " UNWATCH OM.EXPLAIN OM.TRACK OM.HISTORY OM.GETAT OM.RESTOREVERSION OM.LIMIT SAVE"
          + " PUBLISH";
  private final Deque<String> history = new ArrayDeque<>();
  private String host = "127.0.0.1";
  private int port = 6380;
  private boolean tls, json, auth;
  private OmCacheClient client;

  public static void main(String[] args) {
    int status;
    try {
      status = new Cli().run(args);
    } catch (Exception e) {
      System.err.println(
          "omcache-cli: " + quote(Objects.toString(e.getMessage(), "Invalid arguments")));
      status = 1;
    }
    if (status != 0) System.exit(status);
  }

  private void connect() throws IOException {
    if (client != null) client.close();
    client = OmCacheClient.connect(host, port, Duration.ofSeconds(10), tls);
    if (auth) {
      String password = System.getenv("OMCACHE_PASSWORD");
      if (password == null) {
        client.close();
        throw new IOException("Missing OMCACHE_PASSWORD");
      }
      try {
        client.auth(System.getenv("OMCACHE_USER"), password);
      } catch (IOException e) {
        client.close();
        throw new IOException("Authentication failed");
      }
    }
  }

  private int run(String[] args) throws IOException {
    int first = 0;
    while (first < args.length && args[first].startsWith("--")) {
      switch (args[first++]) {
        case "--host" -> host = args[first++];
        case "--port" -> port = Integer.parseInt(args[first++]);
        case "--tls" -> tls = true;
        case "--auth" -> auth = true;
        case "--json" -> json = true;
        case "--help" -> {
          System.out.print(HELP);
          return 0;
        }
        case "--" -> {
          return session(Arrays.copyOfRange(args, first, args.length));
        }
        default -> throw new IllegalArgumentException("Unknown option. Use --help");
      }
    }
    return session(Arrays.copyOfRange(args, first, args.length));
  }

  private int session(String[] command) throws IOException {
    try {
      connect();
      if (command.length > 0) return execute(command) ? 0 : 1;
      var reader = new BufferedReader(new InputStreamReader(System.in, UTF_8));
      boolean interactive = System.console() != null;
      boolean failed = false;
      while (true) {
        if (interactive) {
          System.err.print(host + ":" + port + "> ");
          System.err.flush();
        }
        String line = reader.readLine();
        if (line == null) break;
        var joined = new StringBuilder();
        while (line.endsWith("\\") && !line.endsWith("\\\\")) {
          joined.append(line, 0, line.length() - 1);
          if (interactive) System.err.print("... ");
          line = reader.readLine();
          if (line == null) throw new EOFException("Unfinished command");
        }
        try {
          String[] args = split(joined.append(line).toString());
          if (args.length == 0) continue;
          String verb = args[0].toUpperCase(Locale.ROOT);
          if (verb.equals(":QUIT") || verb.equals("EXIT")) break;
          if (verb.equals(":RECONNECT")) {
            connect();
            continue;
          }
          if (verb.equals(":HELP") || verb.equals("HELP")) {
            System.out.print(HELP);
            continue;
          }
          if (verb.equals(":HISTORY")) {
            history.forEach(System.out::println);
            continue;
          }
          if (verb.equals(":COMPLETE")) {
            String prefix = args.length > 1 ? args[1].toUpperCase(Locale.ROOT) : "";
            for (String name : COMMANDS.split(" "))
              if (name.startsWith(prefix)) System.out.println(name);
            continue;
          }
          if (List.of(COMMANDS.split(" ")).contains(verb)) {
            if (history.size() == 50) history.removeFirst();
            history.addLast(verb);
          }
          long start = System.nanoTime();
          if (!execute(args)) failed = true;
          if (interactive)
            System.err.printf(Locale.ROOT, "%.3f ms%n", (System.nanoTime() - start) / 1e6);
          if (verb.equals("QUIT")) break;
        } catch (IOException | IllegalArgumentException e) {
          System.err.println(
              "Error " + quote(Objects.toString(e.getMessage(), "Connection interrupted")));
          failed = true;
          if (!interactive && client.isClosed()) break;
        }
      }
      return failed && !interactive ? 1 : 0;
    } finally {
      if (client != null) client.close();
    }
  }

  private boolean execute(String[] args) throws IOException {
    Object reply;
    if (args[0].equalsIgnoreCase(":export")) {
      if (args.length != 3) throw new IllegalArgumentException(":export KEY PATH");
      reply = client.command("GET", args[1]);
      if (reply == null) throw new IOException("Key does not exist");
      if (reply instanceof byte[] value) {
        Files.write(Path.of(args[2]), value, StandardOpenOption.CREATE_NEW);
        reply = "OK";
      }
    } else if (args[0].equalsIgnoreCase(":import")) {
      if (args.length != 3) throw new IllegalArgumentException(":import KEY PATH");
      try (InputStream in = Files.newInputStream(Path.of(args[2]))) {
        byte[] value = in.readNBytes(1048577);
        if (value.length > 1048576) throw new IOException("File exceeds 1 MiB");
        reply =
            client.raw("SET".getBytes(UTF_8), args[1].getBytes(UTF_8), value, "NX".getBytes(UTF_8));
        if (reply == null) throw new IOException("Key already exists");
      }
    } else reply = client.command(args);
    String text = format(reply, json);
    if (!json
        && System.console() != null
        && System.getenv("NO_COLOR") == null
        && System.getenv("TERM") != null) {
      String color = reply instanceof Resp.Error ? "31" : reply instanceof Long ? "36" : "32";
      text = "\033[" + color + "m" + text + "\033[0m";
    }
    System.out.println(text);
    return !(reply instanceof Resp.Error);
  }

  static String[] split(String line) {
    var words = new ArrayList<String>();
    var token = new StringBuilder();
    char quote = 0;
    boolean started = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (quote == 0 && Character.isWhitespace(c)) {
        if (started) words.add(token.toString());
        token.setLength(0);
        started = false;
        continue;
      }
      started = true;
      if (c == '\\' && i + 1 < line.length()) {
        char next = line.charAt(i + 1);
        if (next == '"' || next == '\'' || next == '\\' || next == ' ') {
          token.append(next);
          i++;
          continue;
        }
      }
      if (quote == 0 && (c == '"' || c == '\'')) quote = c;
      else if (quote != 0 && c == quote) quote = 0;
      else token.append(c);
    }
    if (quote != 0) throw new IllegalArgumentException("Unclosed quote");
    if (started) words.add(token.toString());
    return words.toArray(String[]::new);
  }

  private static String quote(String s) {
    var out = new StringBuilder("\"");
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '"' || c == '\\') out.append('\\').append(c);
      else if (Character.isISOControl(c)) out.append(String.format("\\u%04x", (int) c));
      else out.append(c);
    }
    return out.append('"').toString();
  }

  static String format(Object value, boolean json) {
    if (value == null) return json ? "null" : "(nil)";
    if (value instanceof Object[] array) {
      var out = new StringJoiner(", ", "[", "]");
      for (Object item : array) out.add(format(item, json));
      return out.toString();
    }
    if (value instanceof byte[] bytes) {
      String s = new String(bytes, UTF_8);
      if (Arrays.equals(bytes, s.getBytes(UTF_8))) return quote(s);
      return "{\"base64\":" + quote(Base64.getEncoder().encodeToString(bytes)) + "}";
    }
    if (value instanceof Resp.Error e)
      return json ? "{\"error\":" + quote(e.message()) + "}" : "(error) " + quote(e.message());
    if (value instanceof Long number) return (json ? "" : "(integer) ") + number;
    String s = value.toString();
    return json || s.chars().anyMatch(Character::isISOControl) ? quote(s) : s;
  }
}
