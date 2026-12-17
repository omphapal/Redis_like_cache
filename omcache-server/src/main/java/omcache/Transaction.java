package omcache;

import java.nio.ByteBuffer;
import java.util.*;

/** One bounded transaction per connection. Only forms validated here may queue. */
final class Transaction {
  private final Set<ByteBuffer> watched = new HashSet<>();
  private final List<byte[][]> commands = new ArrayList<>();
  private boolean dirty, failed, active;
  private int bytes;

  void changed(ByteBuffer key) {
    if (!watched.isEmpty() && watched.contains(key)) dirty = true;
  }

  private void reset() {
    watched.clear();
    commands.clear();
    bytes = 0;
    active = failed = dirty = false;
  }

  private Resp.Error error(String message) {
    if (active) failed = true;
    return new Resp.Error(message);
  }

  boolean handles(String cmd) {
    return active
        || switch (cmd) {
          case "WATCH", "UNWATCH", "MULTI", "EXEC", "DISCARD" -> true;
          default -> false;
        };
  }

  Object run(Engine db, String cmd, byte[][] a) {
    switch (cmd) {
      case "WATCH" -> {
        if (active || a.length < 2 || watched.size() + a.length > 65)
          return error("ERR invalid WATCH");
        for (int i = 1; i < a.length; i++)
          if (a[i].length > 1024) return error("ERR watch key too large");
        for (int i = 1; i < a.length; i++) {
          db.version(a[i]);
          watched.add(ByteBuffer.wrap(a[i]));
        }
        return "OK";
      }
      case "UNWATCH" -> {
        if (active || a.length != 1) return error("ERR invalid UNWATCH");
        reset();
        return "OK";
      }
      case "MULTI" -> {
        if (active || a.length != 1) return error("ERR invalid or nested MULTI");
        active = true;
        return "OK";
      }
      case "DISCARD" -> {
        if (!active || a.length != 1) return error("ERR invalid DISCARD");
        reset();
        return "OK";
      }
      case "EXEC" -> {
        if (!active || a.length != 1) return error("ERR invalid EXEC");
        try {
          if (failed)
            return new Resp.Error("EXECABORT Transaction discarded because of previous errors.");
          for (var k : watched) db.version(k.array());
          if (dirty) return Resp.NULL_ARRAY;
          Object[] replies = new Object[commands.size()];
          for (int i = 0; i < replies.length; i++) replies[i] = db.execute(commands.get(i));
          return replies;
        } finally {
          reset();
        }
      }
    }
    boolean valid =
        switch (cmd) {
          case "PING" -> a.length <= 2;
          case "GET", "TYPE", "INCR", "DECR", "PTTL", "TTL", "PERSIST", "STRLEN", "ECHO" ->
              a.length == 2;
          case "SET" -> a.length >= 3;
          case "INCRBY", "DECRBY", "APPEND", "EXPIRE", "PEXPIRE", "SETNX" -> a.length == 3;
          case "DEL", "EXISTS" -> a.length >= 2;
          case "MSET" -> a.length >= 3 && a.length % 2 == 1;
          default -> false;
        };
    if (!valid) return error("ERR unsupported command or wrong arity inside MULTI");
    for (byte[] b : a) bytes += b.length + 16;
    if (commands.size() >= 8 || bytes > 131072 || failed)
      return error("ERR transaction queue limit or dirty transaction");
    commands.add(a);
    return "QUEUED";
  }
}
