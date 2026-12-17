package omcache.spring;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.LongAdder;
import omcache.*;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.SimpleKey;
import org.springframework.cache.support.AbstractValueAdaptingCache;
import org.springframework.cache.support.NullValue;

/** Spring Cache adapter backed by a private Engine or a loopback ClientPool. */
public final class OmCacheManager implements CacheManager, AutoCloseable {
  private final OmCacheProperties config;
  private final Engine engine;
  private final ClientPool pool;
  private final ScheduledExecutorService expiry;
  private final Map<String, Cache> caches = new ConcurrentHashMap<>();
  private final LongAdder hits = new LongAdder(),
      misses = new LongAdder(),
      writes = new LongAdder();
  private volatile boolean closed;

  public OmCacheManager(OmCacheProperties p) {
    config = p;
    if (p.mode() == OmCacheProperties.Mode.REMOTE) {
      engine = null;
      expiry = null;
      pool =
          new ClientPool(
              p.poolSize(),
              p.timeout(),
              () -> OmCacheClient.connect("127.0.0.1", p.port(), p.timeout(), false));
    } else {
      pool = null;
      engine = new Engine((long) p.maxMemoryMb() << 20, "noeviction", false);
      expiry =
          Executors.newSingleThreadScheduledExecutor(
              Thread.ofPlatform().daemon().name("omcache-spring-expiry").factory());
      expiry.scheduleWithFixedDelay(
          () -> {
            synchronized (engine) {
              engine.tick();
            }
          },
          50,
          50,
          TimeUnit.MILLISECONDS);
    }
  }

  public Cache getCache(String name) {
    if (closed) throw new IllegalStateException("Cache manager closed");
    return caches.computeIfAbsent(name, Region::new);
  }

  public Collection<String> getCacheNames() {
    return Set.copyOf(caches.keySet());
  }

  public Map<String, Long> statistics() {
    return Map.of("hits", hits.sum(), "misses", misses.sum(), "writes", writes.sum());
  }

  public boolean ping() {
    return "PONG".equals(command("PING"));
  }

  private Object command(String... args) {
    if (closed) throw new IllegalStateException("Cache manager closed");
    Object reply;
    if (engine != null) {
      byte[][] bytes = new byte[args.length][];
      for (int i = 0; i < args.length; i++) bytes[i] = args[i].getBytes(UTF_8);
      synchronized (engine) {
        reply = engine.execute(bytes);
      }
    } else {
      try {
        reply = pool.command(args);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted while acquiring cache connection", e);
      } catch (IOException e) {
        throw new IllegalStateException("Cache transport failure", e);
      }
    }
    if (reply instanceof Resp.Error error) throw new IllegalStateException(error.message());
    if (reply instanceof byte[] bytes) return new String(bytes, UTF_8);
    return reply;
  }

  @Override
  public void close() {
    closed = true;
    if (expiry != null) expiry.shutdownNow();
    if (pool != null) pool.close();
    caches.clear();
  }

  /** Closed scalar set avoids polymorphic deserialization of untrusted values. */
  private static String encode(Object value) {
    return switch (value) {
      case null -> "n";
      case String s -> "s" + s;
      case Long n -> "l" + n;
      case Integer n -> "i" + n;
      case Boolean b -> b ? "t" : "f";
      case Double n -> "d" + n;
      case UUID id -> "u" + id;
      case byte[] bytes -> "b" + Base64.getEncoder().encodeToString(bytes);
      default ->
          throw new IllegalArgumentException(
              "Unsupported cache type " + value.getClass().getName());
    };
  }

  private static Object decode(String value) {
    if (value == null) return null;
    if (value.isEmpty()) throw new IllegalStateException("Empty cache encoding");
    String body = value.substring(1);
    return switch (value.charAt(0)) {
      case 'n' -> NullValue.INSTANCE;
      case 's' -> body;
      case 'l' -> Long.valueOf(body);
      case 'i' -> Integer.valueOf(body);
      case 't' -> true;
      case 'f' -> false;
      case 'd' -> Double.valueOf(body);
      case 'u' -> UUID.fromString(body);
      case 'b' -> Base64.getDecoder().decode(body);
      default -> throw new IllegalStateException("Unexpected cache encoding");
    };
  }

  private static String token(String s) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(UTF_8));
  }

  private final class Region extends AbstractValueAdaptingCache {
    private final String name, prefix, generation, ttl;
    private final Object[] stripes = new Object[64];

    Region(String name) {
      super(true);
      this.name = name;
      prefix = config.prefix() + ":" + token(name) + ":";
      generation = prefix + "generation";
      ttl = Long.toString(config.ttl().toMillis());
      Arrays.setAll(stripes, ignored -> new Object());
    }

    public String getName() {
      return name;
    }

    public Object getNativeCache() {
      return engine == null ? pool : engine;
    }

    // A unique generation avoids KEYS, FLUSHDB, and database-wide scans.
    // A missing generation can never bring a previously cleared region back.
    private String key(Object key) {
      String encoded = SimpleKey.EMPTY.equals(key) ? "empty" : encode(key);
      String epoch = (String) command("GET", generation);
      if (epoch == null) {
        String candidate = UUID.randomUUID().toString();
        if (command("SET", generation, candidate, "NX") != null) epoch = candidate;
        else epoch = (String) command("GET", generation);
      }
      if (epoch == null) throw new IllegalStateException("Missing cache generation");
      return prefix + UUID.fromString(epoch) + ":" + token(encoded);
    }

    protected Object lookup(Object key) {
      Object value = decode((String) command("GET", key(key)));
      if (value == null) misses.increment();
      else hits.increment();
      return value;
    }

    @SuppressWarnings("unchecked")
    public <T> T get(Object key, Callable<T> loader) {
      synchronized (
          stripes[Math.floorMod(Arrays.deepHashCode(new Object[] {key}), stripes.length)]) {
        ValueWrapper cached = get(key);
        if (cached != null) return (T) cached.get();
        T value;
        try {
          value = loader.call();
        } catch (Exception e) {
          throw new ValueRetrievalException(key, loader, e);
        }
        put(key, value);
        return value;
      }
    }

    public void put(Object key, Object value) {
      command("SET", key(key), encode(value), "PX", ttl);
      writes.increment();
    }

    public ValueWrapper putIfAbsent(Object key, Object value) {
      String destination = key(key);
      String encoded = encode(value);
      for (int attempt = 0; attempt < 4; attempt++) {
        if (command("SET", destination, encoded, "NX", "PX", ttl) != null) {
          writes.increment();
          return null;
        }
        Object previous = decode((String) command("GET", destination));
        if (previous != null) return toValueWrapper(previous);
      }
      throw new IllegalStateException("Concurrent modification during putIfAbsent");
    }

    public void evict(Object key) {
      evictIfPresent(key);
    }

    public boolean evictIfPresent(Object key) {
      return ((Long) command("DEL", key(key))) > 0;
    }

    public void clear() {
      command("SET", generation, UUID.randomUUID().toString());
    }
  }
}
