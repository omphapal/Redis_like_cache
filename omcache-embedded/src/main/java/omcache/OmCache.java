package omcache;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/**
 * Embedded UTF-8 string cache. All access to the private Engine is serialized. Suppliers run
 * outside the monitor and may not recursively load their key.
 */
public final class OmCache implements AutoCloseable {
  private final Engine engine;
  private final Map<String, Flight> flights = new HashMap<>();
  private final Map<String, Set<String>> tags = new HashMap<>();
  private final ScheduledThreadPoolExecutor clock =
      new ScheduledThreadPoolExecutor(
          1, Thread.ofPlatform().daemon().name("omcache-expiry").factory());
  private final ThreadPoolExecutor workers =
      new ThreadPoolExecutor(
          0,
          64,
          30,
          TimeUnit.SECONDS,
          new SynchronousQueue<>(),
          Thread.ofVirtual().name("omcache-load-", 0).factory());
  private final long timeout, negative, refresh, stale;
  private boolean closed;

  private static final class Flight {
    final CompletableFuture<String> result = new CompletableFuture<>();
    Future<?> work;
    ScheduledFuture<?> alarm;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private long budget = 64L << 20;
    private long timeout = 5_000, negative = 0, refresh = 0, stale = 0;

    public Builder maxMemoryMB(int mb) {
      if (mb < 1) throw new IllegalArgumentException("Memory must be positive");
      budget = (long) mb << 20;
      return this;
    }

    public Builder loaderTimeout(Duration d) {
      timeout = millis(d, false);
      return this;
    }

    public Builder negativeTtl(Duration d) {
      negative = millis(d, true);
      return this;
    }

    public Builder refreshAhead(Duration d) {
      refresh = millis(d, true);
      return this;
    }

    public Builder staleWhileRevalidate(Duration d) {
      stale = millis(d, true);
      return this;
    }

    public OmCache build() {
      return new OmCache(this);
    }
  }

  private static long millis(Duration duration, boolean zero) {
    if (duration.isNegative() || (!duration.isZero() || !zero) && duration.toMillis() < 1)
      throw new IllegalArgumentException("Duration must be at least one millisecond");
    return duration.toMillis();
  }

  private OmCache(Builder b) {
    engine = new Engine(b.budget, "noeviction", false);
    timeout = b.timeout;
    negative = b.negative;
    refresh = b.refresh;
    stale = b.stale;
    clock.setRemoveOnCancelPolicy(true);
    clock.scheduleWithFixedDelay(
        () -> {
          synchronized (this) {
            if (!closed) engine.tick();
          }
        },
        50,
        50,
        TimeUnit.MILLISECONDS);
  }

  private Object call(String... args) {
    if (closed) throw new IllegalStateException("Cache closed");
    byte[][] bytes = new byte[args.length][];
    for (int i = 0; i < args.length; i++) bytes[i] = args[i].getBytes(UTF_8);
    Object result = engine.execute(bytes);
    if (result instanceof Resp.Error e) throw new IllegalStateException(e.message());
    return result;
  }

  // A private marker distinguishes negative entries, permanent values, and
  // loaded values with a refresh window. Empty strings stay distinct from nil.
  private String read(String key) {
    byte[] bytes = (byte[]) call("GET", key);
    return bytes == null ? null : new String(bytes, UTF_8);
  }

  public synchronized String get(String key) {
    String item = read(key);
    return item == null || item.equals("-") ? null : item.substring(1);
  }

  public synchronized void set(String key, String value) {
    put(key, value, Set.of());
  }

  public synchronized void put(String key, String value, Set<String> labels) {
    Set<String> copy = Set.copyOf(labels);
    if (copy.size() > 32
        || copy.stream().anyMatch(t -> t.length() > 128)
        || (!copy.isEmpty() && !tags.containsKey(key) && tags.size() >= 4096))
      throw new IllegalArgumentException("Tag budget exceeded");
    call("SET", key, "=" + Objects.requireNonNull(value));
    if (copy.isEmpty()) tags.remove(key);
    else tags.put(key, copy);
    cancel(key);
  }

  public synchronized void invalidate(String key) {
    call("DEL", key);
    tags.remove(key);
    cancel(key);
  }

  public synchronized int invalidateTag(String tag) {
    if (closed) throw new IllegalStateException("Cache closed");
    List<String> matches =
        tags.entrySet().stream()
            .filter(e -> e.getValue().contains(tag))
            .map(Map.Entry::getKey)
            .toList();
    matches.forEach(this::invalidate);
    return matches.size();
  }

  private void cancel(String key) {
    Flight pending = flights.remove(key);
    if (pending != null) {
      pending.alarm.cancel(false);
      pending.work.cancel(true);
      pending.result.cancel(false);
    }
  }

  public String getOrLoad(String key, Duration ttl, Supplier<String> loader) {
    Objects.requireNonNull(loader);
    long ms = millis(ttl, false);
    long lifetime = Math.addExact(ms, stale);
    Flight pending;
    synchronized (this) {
      String item = read(key);
      if ("-".equals(item)) return null;
      if (item != null) {
        if (item.startsWith("=")) return item.substring(1);
        long remaining = (Long) call("PTTL", key);
        if (remaining >= 0) {
          if (remaining - stale <= refresh && !flights.containsKey(key)) {
            try {
              start(key, lifetime, loader);
            } catch (RejectedExecutionException busy) {
              /* Still serve the existing value. */
            }
          }
          return item.substring(1);
        }
      }
      pending = flights.get(key);
      if (pending == null) pending = start(key, lifetime, loader);
    }
    return pending.result.join();
  }

  private Flight start(String key, long lifetime, Supplier<String> loader) {
    Flight pending = new Flight();
    pending.work =
        workers.submit(
            () -> {
              try {
                String value = loader.get();
                synchronized (this) {
                  if (flights.get(key) != pending) return;
                  if (value != null) call("SET", key, "+" + value, "PX", Long.toString(lifetime));
                  else if (negative > 0) call("SET", key, "-", "PX", Long.toString(negative));
                  else call("DEL", key);
                  flights.remove(key);
                  pending.alarm.cancel(false);
                  pending.result.complete(value);
                }
              } catch (Throwable failure) {
                synchronized (this) {
                  if (flights.remove(key, pending)) {
                    pending.alarm.cancel(false);
                    pending.result.completeExceptionally(failure);
                  }
                }
              }
            });
    flights.put(key, pending);
    pending.alarm =
        clock.schedule(
            () -> {
              synchronized (this) {
                if (flights.remove(key, pending)) {
                  pending.work.cancel(true);
                  pending.result.completeExceptionally(
                      new TimeoutException("Loader deadline exceeded"));
                }
              }
            },
            timeout,
            TimeUnit.MILLISECONDS);
    return pending;
  }

  @Override
  public synchronized void close() {
    closed = true;
    List.copyOf(flights.keySet()).forEach(this::cancel);
    tags.clear();
    workers.shutdownNow();
    clock.shutdownNow();
  }
}
