package omcache;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Bounded, isolated loopback workload. Does not connect to any running database. */
final class Benchmark {
  public static void main(String[] args) throws Exception {
    int count = args.length > 0 ? Integer.parseInt(args[0]) : 10000;
    int clients = args.length > 1 ? Integer.parseInt(args[1]) : 2;
    int depth = args.length > 2 ? Integer.parseInt(args[2]) : 8;
    if (count < 100 || count > 100000 || clients < 1 || clients > 64 || depth < 1 || depth > 64)
      throw new IllegalArgumentException("Use 100..100000 keys, 1..64 clients and depth 1..64");
    var s = new Server(new Options(0, 0, 96, "noeviction", false, null, false, false, 128));
    var t =
        Thread.ofPlatform()
            .start(
                () -> {
                  try {
                    s.run();
                  } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                  }
                });
    try {
      String payload = "v".repeat(32);
      try (var client = OmCacheClient.connect("127.0.0.1", s.port())) {
        for (int i = 0; i < count; i += 64) {
          List<String[]> batch = new ArrayList<>();
          for (int k = i; k < Math.min(i + 64, count); k++)
            batch.add(new String[] {"SET", "bench:" + k, payload});
          for (Object r : client.pipeline(batch))
            if (!"OK".equals(r)) throw new IOException("SET failed");
        }
      }
      System.out.printf(
          "Loopback mixed 90%% GET 10%% SET, 32 bytes, %d keys, %d clients, pipeline %d%n",
          count, clients, depth);
      for (int rep = 0; rep <= 3; rep++) {
        int batches = Math.max(5, (rep == 0 ? 5000 : 25000) / (clients * depth));
        long[] elapsed = new long[batches * clients];
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
          var ready = new CountDownLatch(clients);
          var go = new CountDownLatch(1);
          List<Future<?>> results = new ArrayList<>();
          for (int c = 0; c < clients; c++) {
            int worker = c;
            results.add(
                pool.submit(
                    () -> {
                      Random rng = new Random(321 + worker);
                      try (var client = OmCacheClient.connect("127.0.0.1", s.port())) {
                        ready.countDown();
                        go.await();
                        for (int j = 0; j < batches; j++) {
                          List<String[]> commands = new ArrayList<>();
                          for (int k = 0; k < depth; k++) {
                            String key = "bench:" + rng.nextInt(count);
                            commands.add(
                                rng.nextInt(10) == 0
                                    ? new String[] {"SET", key, payload}
                                    : new String[] {"GET", key});
                          }
                          long then = System.nanoTime();
                          var reply = client.pipeline(commands);
                          elapsed[worker * batches + j] = System.nanoTime() - then;
                          for (Object r : reply)
                            if (!(r instanceof byte[] b && b.length == 32) && !"OK".equals(r))
                              throw new IOException("Unexpected response");
                        }
                      }
                      return null;
                    }));
          }
          boolean all = ready.await(10, TimeUnit.SECONDS);
          long begin = System.nanoTime();
          go.countDown();
          if (!all) throw new IOException("Client startup timeout");
          for (var f : results) f.get();
          long duration = System.nanoTime() - begin;
          Arrays.sort(elapsed);
          int n = elapsed.length;
          System.out.printf(
              Locale.ROOT,
              "%s %.0f ops/s, batch p50 %.1f p95 %.1f p99 %.1f us, %d requests%n",
              rep == 0 ? "Warmup" : "Run " + rep,
              n * depth * 1e9 / duration,
              elapsed[n / 2] / 1e3,
              elapsed[(int) (n * .95)] / 1e3,
              elapsed[(int) (n * .99)] / 1e3,
              n * depth);
        }
      }
    } finally {
      s.stop();
      t.join();
    }
  }
}
