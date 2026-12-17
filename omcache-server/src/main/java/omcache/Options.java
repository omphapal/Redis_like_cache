package omcache;

import java.io.*;
import java.nio.file.*;
import java.util.*;

record Options(
    int port,
    int http,
    int memory,
    String policy,
    boolean diagnostics,
    Path data,
    boolean aof,
    boolean auth,
    int clients) {
  static Options parse(String... args) throws IOException {
    var p = new Properties();
    int i = 0;
    if (args.length > 1 && args[0].equals("--config")) {
      try (var reader = Files.newBufferedReader(Path.of(args[1]))) {
        p.load(reader);
      }
      i += 2;
    }
    for (; i < args.length; i++) {
      String k = args[i];
      if (!k.startsWith("--")) throw new IllegalArgumentException("Expected --option");
      k = k.substring(2);
      boolean flag = Set.of("dashboard", "diagnostics", "aof", "auth").contains(k);
      if (!flag && i + 1 == args.length) throw new IllegalArgumentException("Missing option value");
      p.setProperty(k, flag ? "true" : args[++i]);
    }
    for (var k : p.stringPropertyNames()) {
      switch (k) {
        case "dashboard", "diagnostics", "aof", "auth" -> {
          if (!Set.of("true", "false").contains(p.getProperty(k)))
            throw new IllegalArgumentException("Invalid boolean");
        }
        case "port", "http", "memory", "policy", "clients", "data" -> {}
        default -> throw new IllegalArgumentException("Unknown configuration option");
      }
    }
    int port = Integer.parseInt(p.getProperty("port", "6380")),
        http = Integer.parseInt(p.getProperty("http", "8090")),
        mb = Integer.parseInt(p.getProperty("memory", "64")),
        clients = Integer.parseInt(p.getProperty("clients", "128"));
    if (port < 1
        || port > 65535
        || http < 1
        || http > 65535
        || clients < 1
        || clients > 1024
        || mb < 1
        || mb > Runtime.getRuntime().maxMemory() / 2097152)
      throw new IllegalArgumentException("Invalid port, clients or memory (use <= half heap)");
    boolean studio = Boolean.parseBoolean(p.getProperty("dashboard")),
        auth = Boolean.parseBoolean(p.getProperty("auth")),
        aof = Boolean.parseBoolean(p.getProperty("aof"));
    if (studio && port == http) throw new IllegalArgumentException("Ports must differ");
    if (aof && !p.containsKey("data") || p.getProperty("data", "ok").isBlank())
      throw new IllegalArgumentException("Specify --data directory");
    if (auth && System.getenv().getOrDefault("OMCACHE_PASSWORD", "").length() < 16)
      throw new IllegalArgumentException("Set OMCACHE_PASSWORD to at least 16 characters");
    return new Options(
        port,
        studio ? http : 0,
        mb,
        p.getProperty("policy", "noeviction"),
        Boolean.parseBoolean(p.getProperty("diagnostics")),
        p.containsKey("data") ? Path.of(p.getProperty("data")) : null,
        aof,
        auth,
        clients);
  }
}
