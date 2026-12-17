package omcache;

import java.io.*;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.*;

/** Bounded independent connections for stateless requests. No command retries. */
public final class ClientPool implements AutoCloseable {
  @FunctionalInterface
  public interface Connector {
    OmCacheClient open() throws IOException;
  }

  private final Connector connector;
  private final Semaphore permits;
  private final long waitMs;
  private final ArrayBlockingQueue<OmCacheClient> idle;
  private boolean closed;

  public ClientPool(int capacity, Duration wait, Connector connector) {
    this.connector = java.util.Objects.requireNonNull(connector);
    waitMs = wait.toMillis();
    if (waitMs < 0) throw new IllegalArgumentException("Negative wait");
    idle = new ArrayBlockingQueue<>(capacity);
    permits = new Semaphore(capacity, true);
  }

  public Object command(String... args) throws IOException, InterruptedException {
    if (args.length == 0) throw new IllegalArgumentException("Missing command");
    switch (args[0].toUpperCase(java.util.Locale.ROOT)) {
      case "MULTI",
          "WATCH",
          "SELECT",
          "HELLO",
          "AUTH",
          "CLIENT",
          "SUBSCRIBE",
          "PSUBSCRIBE",
          "MONITOR",
          "QUIT",
          "RESET",
          "READONLY",
          "SSUBSCRIBE" ->
          throw new IllegalArgumentException("Use a dedicated connection");
    }
    if (!permits.tryAcquire(waitMs, TimeUnit.MILLISECONDS))
      throw new SocketTimeoutException("Pool exhausted");
    OmCacheClient client = null;
    try {
      synchronized (this) {
        if (closed) throw new IOException("Pool closed");
        client = idle.poll();
      }
      if (client == null) client = connector.open();
      return client.command(args);
    } finally {
      synchronized (this) {
        if (client != null && (closed || client.isClosed() || !idle.offer(client))) client.close();
      }
      permits.release();
    }
  }

  public synchronized void close() {
    closed = true;
    OmCacheClient client;
    while ((client = idle.poll()) != null) client.close();
  }
}
