package omcache;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

public final class Server implements AutoCloseable {
  private final Selector selector = Selector.open();
  private final ServerSocketChannel listener = ServerSocketChannel.open();
  private final Set<Peer> peers = new HashSet<>();
  private final BlockingQueue<Runnable> tasks = new ArrayBlockingQueue<>(64);
  private final String id = UUID.randomUUID().toString();
  private final Engine db;
  private final Options config;
  private final Journal journal;
  private long reserved;

  private void persist() {
    if (journal != null)
      try {
        journal.flush();
      } catch (IOException ex) {
        throw new UncheckedIOException(ex);
      }
  }

  private final int port;
  private final Dashboard dashboard;
  private Control control;

  int port() {
    return port;
  }

  private volatile Map<String, Object> sample;
  private final long[] times = new long[65536];
  private int ops;
  private long queued, received, sent;
  private long sampleStart = System.nanoTime();
  private long lastSave;
  private final Deque<Map<String, Object>> slow = new ArrayDeque<>();

  private void record(long nanos, byte[] name) {
    times[ops++ & 65535] = nanos;
    if (config.diagnostics() && nanos >= 5_000_000L) {
      String cmd =
          name.length > 32
              ? ""
              : new String(name, StandardCharsets.US_ASCII).toUpperCase(Locale.ROOT);
      String category =
          switch (cmd) {
            case "SET",
                "GET",
                "MSET",
                "MGET",
                "SCAN",
                "EXEC",
                "SAVE",
                "INCR",
                "DEL",
                "HSET",
                "LPUSH",
                "ZADD",
                "SADD",
                "PUBLISH" ->
                cmd;
            default -> "OTHER";
          };
      slow.addFirst(
          Map.of("command", category, "at", System.currentTimeMillis(), "ms", nanos / 1e6));
      if (slow.size() > 24) slow.removeLast();
    }
  }

  private volatile boolean running = true;
  private final CountDownLatch stopped = new CountDownLatch(1);

  Server(Options config) throws IOException {
    this.config = config;

    int http = config.http();
    boolean diagnostics = config.diagnostics();
    db = new Engine(config.memory() * 1048576L, config.policy(), diagnostics);
    journal = config.data() == null ? null : new Journal(config.data(), db, config.aof());
    db.onChange =
        k -> {
          if (journal != null) journal.changed(k);
          var key = ByteBuffer.wrap(k);
          for (Peer p : peers) p.tx.changed(key);
        };
    listener.bind(new InetSocketAddress("127.0.0.1", config.port()));
    port = ((InetSocketAddress) listener.getLocalAddress()).getPort();
    listener.configureBlocking(false);
    listener.register(selector, SelectionKey.OP_ACCEPT);
    publish();
    dashboard = http == 0 ? null : new Dashboard(http, this::submit, () -> sample, diagnostics);
    System.out.println("OmCache listening on 127.0.0.1:" + port);
  }

  Object submit(Function<Engine, Object> fn) {
    var f = new FutureTask<>(() -> fn.apply(db));
    if (!tasks.offer(f)) throw new RejectedExecutionException();
    selector.wakeup();
    try {
      return f.get(3, TimeUnit.SECONDS);
    } catch (Exception e) {
      f.cancel(false);
      throw new IllegalStateException(e);
    }
  }

  private void publish() {
    var m = new LinkedHashMap<String, Object>(db.metrics());
    m.put("instanceId", id);
    m.put("serverPort", port);
    m.put("at", System.currentTimeMillis());
    m.put("clients", peers.size());
    long now = System.nanoTime();
    double elapsed = Math.max(1, now - sampleStart) / 1e9;
    m.put("ops", Math.round(ops / elapsed));
    sampleStart = now;
    m.put("rx", received);
    m.put("tx", sent);
    m.put("queued", queued);
    m.put("maxClients", config.clients());
    m.put("budget", config.memory() * 1048576L);
    m.put("policy", config.policy());
    m.put("auth", config.auth());
    m.put(
        "persistence",
        journal == null ? "Memory only" : config.aof() ? "Snapshot + AOF" : "Manual snapshot");
    m.put("lastSave", lastSave == 0 ? null : lastSave);
    m.put("aofBytes", journal == null ? null : journal.size());
    m.put("slow", config.diagnostics() ? List.copyOf(slow) : null);
    m.put(
        "gcMs",
        java.lang.management.ManagementFactory.getGarbageCollectorMXBeans().stream()
            .mapToLong(g -> Math.max(0, g.getCollectionTime()))
            .sum());
    if (java.lang.management.ManagementFactory.getOperatingSystemMXBean()
        instanceof com.sun.management.OperatingSystemMXBean os) {
      double cpu = os.getProcessCpuLoad();
      m.put("cpu", cpu < 0 ? null : cpu * 100);
    }
    int n = Math.min(ops, times.length);
    Arrays.sort(times, 0, n);
    m.put("samples", n);
    m.put("p50", n == 0 ? null : times[(int) Math.ceil(n * .5) - 1] / 1000.0);
    m.put("p95", n == 0 ? null : times[(int) Math.ceil(n * .95) - 1] / 1000.0);
    m.put("p99", n == 0 ? null : times[(int) Math.ceil(n * .99) - 1] / 1000.0);
    Runtime r = Runtime.getRuntime();
    m.put("heap", r.totalMemory() - r.freeMemory());
    sample = m;
    ops = 0;
  }

  private static boolean isSubscription(String cmd) {
    return switch (cmd) {
      case "SUBSCRIBE", "UNSUBSCRIBE", "PSUBSCRIBE", "PUNSUBSCRIBE" -> true;
      default -> false;
    };
  }

  private final class Peer {
    final SocketChannel socket;
    final SelectionKey key;
    final ByteBuffer input = ByteBuffer.allocate(8192);
    final Resp.Decoder decoder = new Resp.Decoder();
    final Deque<ByteBuffer> output = new ArrayDeque<>();
    long last = System.nanoTime();
    int pending;
    boolean closing, endOfInput;
    final Set<Binary> channels = new LinkedHashSet<>(), patterns = new LinkedHashSet<>();

    int subscriptions() {
      return channels.size() + patterns.size();
    }

    Object subscribe(String cmd, byte[][] args) {
      boolean pattern = cmd.startsWith("P");
      boolean add = cmd.endsWith("SUBSCRIBE") && !cmd.contains("UNSUBSCRIBE");
      if (args.length != 2 || args[1].length > 256)
        return new Resp.Error("ERR supply one channel or pattern up to 256 bytes");
      var target = pattern ? patterns : channels;
      Binary name = new Binary(args[1]);
      if (add) {
        if (subscriptions() >= 32 && !target.contains(name))
          return new Resp.Error("ERR subscription limit");
        target.add(name);
      } else target.remove(name);
      return new Object[] {
        Engine.bytes(cmd.toLowerCase(Locale.ROOT)), args[1], (long) subscriptions()
      };
    }

    boolean deliver(Object[] message) {
      try {
        if (pending > 1048576) throw new IOException("subscriber stalled");
        reply(message);
        key.interestOpsOr(SelectionKey.OP_WRITE);
        return true;
      } catch (IOException ex) {
        drop();
        return false;
      }
    }

    Object publish(byte[][] a) {
      if (a.length != 3 || a[1].length > 256 || a[2].length > 65536)
        return new Resp.Error("ERR expected channel up to 256 bytes and message up to 64 KiB");
      Binary channel = new Binary(a[1]);
      long sentCount = 0;
      for (Peer p : List.copyOf(peers)) {
        if (p.closing || p.subscriptions() == 0) continue;
        if (p.channels.contains(channel)) {
          if (!p.deliver(new Object[] {Engine.bytes("message"), a[1], a[2]})) continue;
          sentCount++;
        }
        for (Binary pattern : p.patterns) {
          if (new Glob(pattern.data).matches(a[1])) {
            if (!p.deliver(new Object[] {Engine.bytes("pmessage"), pattern.data, a[1], a[2]}))
              break;
            sentCount++;
          }
        }
      }
      return sentCount;
    }

    final Transaction tx = new Transaction();
    boolean authorized = !config.auth();
    int failures, held;

    Peer(SocketChannel s) throws IOException {
      socket = s;
      s.configureBlocking(false);
      s.setOption(StandardSocketOptions.TCP_NODELAY, true);
      key = s.register(selector, SelectionKey.OP_READ, this);
      peers.add(this);
    }

    void drop() {
      if (!peers.remove(this)) return;
      queued -= pending;
      reserved -= held;
      key.cancel();
      try {
        socket.close();
      } catch (IOException ignored) {
      }
    }

    void reply(Object value) throws IOException {
      byte[] b = Resp.encode(value);
      if (pending + b.length > 18 << 20 || queued + b.length > 32 << 20)
        throw new IOException("output limit");
      output.add(ByteBuffer.wrap(b));
      queued += b.length;
      pending += b.length;
    }

    void process() throws IOException {
      input.flip();
      for (int i = 0; i < 64 && input.hasRemaining() && !closing && pending < 262144; i++) {
        byte[][] a;
        try {
          a = decoder.next(input);
        } catch (IOException ex) {
          reply(new Resp.Error("ERR Protocol error"));
          closing = true;
          break;
        }
        reserved -= held;
        held = decoder.reserved();
        reserved += held;
        if (reserved > 16 << 20) throw new IOException("input limit");
        if (a == null) break;
        long start = System.nanoTime();
        Object v = command(a);
        persist();
        record(System.nanoTime() - start, a[0]);
        reply(v);
      }
      input.compact();
      if (endOfInput && input.position() == 0) closing = true;
      if (closing && pending == 0) {
        drop();
        return;
      }
      key.interestOps(
          (closing || endOfInput || pending >= 262144 ? 0 : SelectionKey.OP_READ)
              | (pending > 0 ? SelectionKey.OP_WRITE : 0));
    }

    Object command(byte[][] a) throws IOException {
      if (a[0].length > 64) return new Resp.Error("ERR invalid command");
      String cmd = new String(a[0], StandardCharsets.US_ASCII).toUpperCase(Locale.ROOT);
      if (cmd.equals("QUIT") && a.length == 1) {
        closing = true;
        return "OK";
      }
      if (cmd.equals("AUTH") && subscriptions() == 0 && !tx.handles(cmd)) {
        if (!config.auth()) return new Resp.Error("ERR AUTH is disabled");
        if ((a.length == 2
                || a.length == 3
                    && Arrays.equals(a[1], "default".getBytes(StandardCharsets.US_ASCII)))
            && java.security.MessageDigest.isEqual(
                System.getenv("OMCACHE_PASSWORD").getBytes(StandardCharsets.UTF_8),
                a[a.length - 1])) {
          authorized = true;
          failures = 0;
          return "OK";
        }
        if (++failures >= 3) closing = true;
        return new Resp.Error("WRONGPASS Invalid credentials");
      }
      if (!authorized) return new Resp.Error("NOAUTH Authentication required");
      if (subscriptions() > 0) {
        if (cmd.equals("PING") && a.length <= 2)
          return new Object[] {Engine.bytes("pong"), a.length == 1 ? new byte[0] : a[1]};
        if (!isSubscription(cmd))
          return new Resp.Error("ERR command unavailable in subscribed mode");
      }
      if (tx.handles(cmd)) return tx.run(db, cmd, a);
      if (isSubscription(cmd)) return subscribe(cmd, a);
      if (cmd.equals("PUBLISH")) return publish(a);
      if (cmd.equals("PUBSUB") && a.length == 3 && Engine.option(a[1]).equals("NUMSUB")) {
        Binary channel = new Binary(a[2]);
        return new Object[] {
          a[2], peers.stream().filter(p -> p.channels.contains(channel)).count()
        };
      }
      if (cmd.equals("SAVE")) {
        if (a.length != 1 || journal == null)
          return new Resp.Error("ERR SAVE requires --data and no arguments");
        try {
          journal.save();
          lastSave = System.currentTimeMillis();
          return "OK";
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      }
      return db.execute(a);
    }

    void service() throws IOException {
      if (key.isWritable()) {
        int budget = 262144;
        while (!output.isEmpty() && budget > 0) {
          ByteBuffer b = output.peek();
          int count = socket.write(b);
          if (count == 0) break;
          last = System.nanoTime();
          pending -= count;
          queued -= count;
          sent += count;
          budget -= count;
          if (!b.hasRemaining()) output.remove();
        }
      }
      if (key.isReadable() && input.hasRemaining()) {
        int count = socket.read(input);
        if (count < 0) endOfInput = true;
        if (count > 0) {
          last = System.nanoTime();
          received += count;
        }
      }
      process();
    }
  }

  void stop() {
    running = false;
    selector.wakeup();
  }

  void run() throws IOException {
    long next = System.nanoTime(), metrics = next + 1_000_000_000L;
    try {
      while (running) {
        selector.select(50);
        var it = selector.selectedKeys().iterator();
        while (it.hasNext()) {
          SelectionKey key = it.next();
          it.remove();
          if (!key.isValid()) continue;
          if (key.isAcceptable()) {
            SocketChannel s = listener.accept();
            if (s != null) {
              if (peers.size() >= config.clients()) s.close();
              else new Peer(s);
            }
          } else {
            Peer p = (Peer) key.attachment();
            try {
              p.service();
            } catch (UncheckedIOException fatal) {
              throw fatal;
            } catch (IOException | RuntimeException ex) {
              p.drop();
            }
          }
        }
        for (int i = 0; i < 8; i++) {
          var task = tasks.poll();
          if (task == null) break;
          task.run();
          persist();
        }
        long now = System.nanoTime();
        if (now >= next) {
          if (control != null && control.requested()) running = false;
          db.tick();
          persist();
          next = now + 50_000_000L;
          if (now >= metrics) {
            for (Peer p : List.copyOf(peers))
              if (now - p.last > 300_000_000_000L && (p.subscriptions() == 0 || p.pending > 0))
                p.drop();
            publish();
            metrics = now + 1_000_000_000L;
          }
        }
      }
    } finally {
      close();
      stopped.countDown();
    }
  }

  public void close() throws IOException {
    if (dashboard != null) dashboard.close();
    for (var p : List.copyOf(peers)) p.drop();
    listener.close();
    selector.close();
    if (journal != null) journal.close();
    if (control != null) control.close();
  }

  public static void main(String[] args) throws Exception {
    if (args.length > 0 && args[0].equals("cli")) {
      Cli.main(Arrays.copyOfRange(args, 1, args.length));
      return;
    }
    if (args.length > 0 && args[0].equals("benchmark")) {
      Benchmark.main(Arrays.copyOfRange(args, 1, args.length));
      return;
    }
    if (args.length > 0 && args[0].equals("stop")) {
      Control.stop(args.length > 1 ? Integer.parseInt(args[1]) : 6380);
      return;
    }
    boolean managed = args.length > 0 && args[0].equals("start");
    var server =
        new Server(Options.parse(managed ? Arrays.copyOfRange(args, 1, args.length) : args));
    if (managed)
      try {
        server.control = new Control(server.port);
      } catch (IOException e) {
        server.close();
        throw e;
      }
    Runtime.getRuntime()
        .addShutdownHook(
            new Thread(
                () -> {
                  server.running = false;
                  server.selector.wakeup();
                  try {
                    server.stopped.await(5, TimeUnit.SECONDS);
                  } catch (InterruptedException ignored) {
                  }
                }));
    server.run();
  }
}
