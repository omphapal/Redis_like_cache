package omcache;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * The state is an ordinary bounded engine item, so expiration, persistence, memory limits and
 * optimistic transactions observe the same mutation.
 */
final class Limiter {
  record Result(byte[] state, long ttl, long allowed, long remaining, long retry) {}

  enum Mode {
    FIXED,
    SLIDING,
    TOKEN,
    LEAKY
  }

  static Result apply(byte[][] args, byte[] old, long now) {
    Mode mode;
    try {
      mode = Mode.valueOf(new String(args[2], US_ASCII).toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("ERR expected FIXED, SLIDING, TOKEN or LEAKY");
    }
    long capacity = Engine.integer(args[3]), window = Engine.integer(args[4]);
    Engine.require(
        capacity > 0 && capacity <= 4096 && window > 0 && window <= 86400000,
        "ERR capacity or window out of range");
    var data = old == null ? null : ByteBuffer.wrap(old);
    long start = now, used = 0;
    if (data != null) {
      Engine.require(
          data.getInt() == mode.ordinal() && data.getInt() == capacity && data.getLong() == window,
          "ERR limiter configuration differs");
      start = data.getLong();
      used = data.getLong();
      now = Math.max(now, start);
    }
    long elapsed = now - start, retry = 0, remaining, ttl = window;
    boolean ok;
    byte[] extra = new byte[0];
    switch (mode) {
      case FIXED -> {
        if (elapsed >= window) {
          start = now;
          used = 0;
        }
        ttl = window - (now - start);
        ok = used < capacity;
        if (ok) used++;
        else retry = ttl;
        remaining = capacity - used;
      }
      case SLIDING -> {
        var stamps = ByteBuffer.allocate((int) capacity * 8);
        if (data != null)
          while (data.hasRemaining()) {
            long at = data.getLong();
            if (now - at < window) stamps.putLong(at);
          }
        ok = stamps.hasRemaining();
        if (ok) stamps.putLong(now);
        else retry = window - (now - stamps.getLong(0));
        remaining = stamps.remaining() / 8;
        start = now;
        extra = java.util.Arrays.copyOf(stamps.array(), stamps.position());
      }
      // Token credits and leaky-bucket occupancy are dual representations
      // of this fixed-point debt. Each request adds window units.
      default -> {
        used = elapsed >= window ? 0 : Math.max(0, used - elapsed * capacity);
        start = now;
        ok = used + window <= capacity * window;
        if (ok) used += window;
        else retry = Math.ceilDiv(used + window - capacity * window, capacity);
        remaining = (capacity * window - used) / window;
        ttl = Math.ceilDiv(used, capacity);
      }
    }
    byte[] state =
        ByteBuffer.allocate(32 + extra.length)
            .putInt(mode.ordinal())
            .putInt((int) capacity)
            .putLong(window)
            .putLong(start)
            .putLong(used)
            .put(extra)
            .array();
    return new Result(state, ttl, ok ? 1 : 0, remaining, retry);
  }
}
