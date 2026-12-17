package omcache;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.LongSupplier;

/** Single-owner database. Never call from a second thread without serialization. */
public final class Engine {
  static final int MAX = 1 << 20, MAX_KEY = 16384;
  private static final String WRONG =
      "WRONGTYPE Operation against a key holding the wrong kind of value";
  private static final String SYNTAX = "ERR syntax error";
  private static final String INTEGER = "ERR value is not an integer or out of range";

  private record Revision(long version, long time, String type, byte[] value) {}

  private final Map<Binary, Deque<Revision>> history = new HashMap<>();

  // Explicit opt-in per key. History is volatile and separate from diagnostics.
  private void remember(Binary key, Item item) {
    if (history.isEmpty()) return;
    var entries = history.get(key);
    if (entries == null) return;
    byte[] bytes =
        item != null && item.type.equals("string") && item.length <= 16384
            ? ((byte[]) item.data).clone()
            : null;
    entries.addFirst(
        new Revision(
            item == null ? ++sequence : item.version,
            now,
            item == null ? "none" : item.type,
            bytes));
    if (entries.size() > 16) entries.removeLast();
  }

  private Object revisions(String cmd, byte[][] a, Binary k, Item item) {
    if (cmd.equals("OM.TRACK")) {
      exact(a, 3);
      if (option(a[2]).equals("OFF")) {
        history.remove(k);
        return "OK";
      }
      require(option(a[2]).equals("ON"), SYNTAX);
      if (!history.containsKey(k)) {
        require(history.size() < 16, "ERR history key limit");
        history.put(k.copy(), new ArrayDeque<>());
        if (item != null) remember(k, item);
      }
      return "OK";
    }
    exact(a, cmd.equals("OM.HISTORY") ? 2 : 3);
    var entries = history.get(k);
    require(entries != null, "ERR call OM.TRACK key ON first");
    if (cmd.equals("OM.HISTORY"))
      return entries.stream()
          .map(
              r ->
                  new Object[] {
                    r.version, r.time, bytes(r.type), r.value == null ? -1L : (long) r.value.length
                  })
          .toArray();
    long target = integer(a[2]);
    boolean restore = cmd.equals("OM.RESTOREVERSION");
    for (var r : entries)
      if (restore ? r.version == target : r.time <= target) {
        if (!restore && r.type.equals("none")) return null;
        require(r.value != null, "ERR revision has no restorable string");
        if (!restore) return r.value.clone();
        store(k, "string", r.value.clone(), item == null ? 0 : item.end);
        return "OK";
      }
    throw new IllegalArgumentException("ERR no recorded revision");
  }

  public java.util.function.Consumer<byte[]> onChange = k -> {};
  private final Table<Item> table = new Table<>();
  private final TreeMap<Long, Item> order = new TreeMap<>();
  private final TreeSet<Item> timers =
      new TreeSet<>(Comparator.comparingLong((Item i) -> i.end).thenComparingLong(i -> i.id));
  private final Map<Binary, Map<String, Object>> events = new LinkedHashMap<>();
  private final LongSupplier clock;
  private final long maxBytes;
  private final String policy;
  private final boolean diagnostics;
  private long now, sequence, bytes, charged, hits, misses, expired, evicted, accesses;

  private static final class Item {
    final Binary key;
    final String type;
    final Object data;
    final long end, length, weight;
    long id, version, last, frequency, created, rank;

    Item(Binary key, String type, Object data, long end) {
      this.key = key;
      this.type = type;
      this.data = data;
      this.end = end;
      if (data instanceof byte[] b) {
        length = b.length;
        weight = 384L + key.data.length + length;
      } else {
        Bucket m = (Bucket) data;
        long total = 0;
        for (var p : m.entrySet())
          total += (type.equals("list") ? 0 : p.getKey().data.length) + p.getValue().data.length;
        length = total;
        weight = 512L + key.data.length + length + m.size() * 192L;
        require(m.size() <= 16384, "ERR collection too large");
      }
      require(length <= MAX, "ERR value too large");
    }

    long ttl(long now) {
      return end == 0 ? -1 : end - now;
    }
  }

  static final class Bucket extends LinkedHashMap<Binary, Binary> {}

  public Engine(long maxBytes, String policy, boolean diagnostics) {
    this(maxBytes, policy, diagnostics, System::currentTimeMillis);
  }

  public Engine(long maxBytes, String policy, boolean diagnostics, LongSupplier clock) {
    require(
        maxBytes > 0
            && Set.of("noeviction", "allkeys-lru", "allkeys-lfu", "fifo", "random", "volatile-ttl")
                .contains(policy),
        "Invalid memory settings");
    this.maxBytes = maxBytes;
    this.policy = policy;
    this.diagnostics = diagnostics;
    this.clock = clock;
  }

  static void require(boolean ok, String msg) {
    if (!ok) throw new IllegalArgumentException(msg);
  }

  static byte[] bytes(Object v) {
    return v.toString().getBytes(StandardCharsets.UTF_8);
  }

  static String text(byte[] b) {
    return new String(b, StandardCharsets.UTF_8);
  }

  static String option(byte[] b) {
    return text(b).toUpperCase(Locale.ROOT);
  }

  static long integer(byte[] b) {
    require(b.length <= 20, INTEGER);
    String s = text(b);
    long x;
    try {
      x = Long.parseLong(s);
    } catch (NumberFormatException ex) {
      throw new IllegalArgumentException(INTEGER);
    }
    require(Long.toString(x).equals(s), INTEGER);
    return x;
  }

  static void arity(byte[][] a, int min, int max) {
    require(a.length >= min && a.length <= max, "ERR wrong number of arguments");
  }

  static void exact(byte[][] a, int n) {
    arity(a, n, n);
  }

  static Binary key(byte[] b) {
    require(b.length <= MAX_KEY, "ERR key too large");
    return new Binary(b);
  }

  private void remove(Item i, String reason) {
    table.remove(i.key);
    order.remove(i.id);
    timers.remove(i);
    remember(i.key, null);
    onChange.accept(i.key.data.clone());
    bytes -= i.length + i.key.data.length;
    charged -= i.weight;
    if (diagnostics) {
      events.remove(i.key);
      events.put(i.key, Map.of("at", now, "reason", reason, "source", "engine"));
      if (events.size() > 256) events.remove(events.keySet().iterator().next());
    }
  }

  private boolean expire(Item i) {
    if (i != null && i.end != 0 && i.end <= now) {
      expired++;
      remove(i, "expired");
      return true;
    }
    return false;
  }

  public void tick() {
    now = clock.getAsLong();
    for (int i = 0; i < 512 && !timers.isEmpty() && expire(timers.first()); i++) {}
  }

  private Item get(Binary k) {
    Item i = table.get(k);
    return expire(i) ? null : i;
  }

  private void touch(Item i) {
    if (i != null) {
      i.last = now;
      i.rank = ++accesses;
      i.frequency++;
    }
  }

  public long version(byte[] k) {
    now = clock.getAsLong();
    Item i = get(key(k));
    return i == null ? 0 : i.version;
  }

  private void commit(Map<Binary, Item> changes) {
    long delta = charged;
    for (var e : changes.entrySet()) {
      Item old = get(e.getKey());
      if (old != null) delta -= old.weight;
      if (e.getValue() != null) delta += e.getValue().weight;
    }
    if (delta > maxBytes) {
      final String oom = "OOM command not allowed when used memory > 'maxmemory'.";
      require(!policy.equals("noeviction"), oom);
      List<Item> victims = new ArrayList<>();
      for (Item i : policy.equals("volatile-ttl") ? timers : order.values()) {
        if (!changes.containsKey(i.key)) victims.add(i);
        if (victims.size() >= 4096) break;
      }
      switch (policy) {
        case "allkeys-lru" -> victims.sort(Comparator.comparingLong(i -> i.rank));
        case "allkeys-lfu" -> victims.sort(Comparator.comparingLong(i -> i.frequency));
        case "random" -> Collections.shuffle(victims);
      }
      int n = 0;
      while (delta > maxBytes && n < victims.size()) delta -= victims.get(n++).weight;
      require(delta <= maxBytes, oom);
      for (int j = 0; j < n; j++) {
        var i = victims.get(j);
        if (!expire(i)) {
          evicted++;
          remove(i, "evicted");
        }
      }
    }
    for (var e : changes.entrySet()) {
      Item i = e.getValue(), old = get(e.getKey());
      if (i == null) {
        if (old != null) remove(old, "deleted");
        continue;
      }
      i.version = ++sequence;
      if (old != null) {
        timers.remove(old);
        i.id = old.id;
        i.created = old.created;
        i.frequency = old.frequency;
        charged -= old.weight;
        bytes -= old.length + old.key.data.length;
      } else {
        i.id = i.version;
        i.created = now;
      }
      charged += i.weight;
      bytes += i.length + i.key.data.length;
      touch(i);
      table.put(i.key, i);
      order.put(i.id, i);
      events.remove(i.key);
      remember(i.key, i);
      onChange.accept(i.key.data.clone());
      if (i.end != 0) timers.add(i);
    }
  }

  private void store(Binary k, String type, Object data, long end) {
    commit(Map.of(k, new Item(k.copy(), type, data, end)));
  }

  private void deadline(Item i, long end) {
    if (end != 0 && end <= now) {
      remove(i, "deleted");
      return;
    }
    store(i.key, i.type, i.data, end);
  }

  public Map<String, Object> metrics() {
    return Map.of(
        "keys",
        order.size(),
        "bytes",
        bytes,
        "estimatedBytes",
        charged,
        "expired",
        expired,
        "evicted",
        evicted,
        "hits",
        hits,
        "misses",
        misses);
  }

  private Map<String, Object> row(Binary k, Item i) {
    Map<String, Object> r = new LinkedHashMap<>();
    r.put("key", Base64.getEncoder().encodeToString(k.data));
    r.put("type", i == null ? "none" : i.type);
    r.put("bytes", i == null ? 0 : i.length);
    r.put("pttl", i == null ? -2 : i.ttl(now));
    return r;
  }

  public List<Map<String, Object>> scanRows(Object[] scanResponse) {
    now = clock.getAsLong();
    var out = new ArrayList<Map<String, Object>>();
    for (Object b : (Object[]) scanResponse[1]) {
      Binary k = key((byte[]) b);
      Item i = get(k);
      if (i != null) out.add(row(k, i));
    }
    return out;
  }

  public Map<String, Object> inspect(byte[] raw, int limit) {
    now = clock.getAsLong();
    Binary k = key(raw);
    Item i = get(k);
    var r = row(k, i);
    boolean string = i != null && i.type.equals("string");
    r.put(
        "value",
        string
            ? Base64.getEncoder()
                .encodeToString(Arrays.copyOf((byte[]) i.data, (int) Math.min(limit, i.length)))
            : null);
    r.put("truncated", string && limit < i.length);
    if (i != null && i.data instanceof Bucket bucket) {
      r.put("count", bucket.size());
      var members = new ArrayList<List<String>>();
      int left = limit;
      for (var entry : bucket.entrySet()) {
        byte[] field = entry.getKey().data, value = entry.getValue().data;
        if (i.type.equals("list")) field = new byte[0];
        if (field.length + value.length > left || members.size() >= 128) break;
        members.add(
            List.of(
                Base64.getEncoder().encodeToString(field),
                Base64.getEncoder().encodeToString(value)));
        left -= field.length + value.length;
      }
      r.put("members", members);
      r.put("truncated", members.size() < bucket.size() && members.size() < 128);
    }
    r.put("version", Long.toString(i == null ? 0 : i.version));
    if (i == null && events.containsKey(k)) r.put("cause", events.get(k));
    return r;
  }

  private Object[] scan(byte[][] a) {
    require(a.length >= 2 && a.length % 2 == 0, SYNTAX);
    long cursor = integer(a[1]), count = 10;
    require(cursor >= 0, INTEGER);
    Glob glob = null;
    String type = null;
    for (int j = 2; j < a.length; j += 2)
      switch (option(a[j])) {
        case "MATCH" -> glob = new Glob(a[j + 1]);
        case "COUNT" -> {
          count = Math.min(512, integer(a[j + 1]));
          require(count > 0, SYNTAX);
        }
        case "TYPE" -> type = text(a[j + 1]);
        default -> throw new IllegalArgumentException(SYNTAX);
      }
    List<byte[]> out = new ArrayList<>();
    var it = order.tailMap(cursor, false).values().iterator();
    int total = 0;
    while (it.hasNext() && count-- > 0) {
      Item i = it.next();
      if (total + i.key.data.length > MAX) break;
      cursor = i.id;
      if (i.end != 0 && i.end <= now
          || type != null && !i.type.equalsIgnoreCase(type)
          || glob != null && !glob.matches(i.key.data)) continue;
      out.add(i.key.data.clone());
      total += i.key.data.length;
    }
    return new Object[] {bytes(order.higherKey(cursor) == null ? 0 : cursor), out.toArray()};
  }

  private long expiry(String opt, byte[] arg, boolean positive) {
    long n = integer(arg);
    if (positive) require(n > 0, "ERR invalid expire time");
    long value = opt.equals("EX") || opt.equals("EXAT") ? Math.multiplyExact(n, 1000) : n;
    return opt.endsWith("AT") ? value : Math.addExact(now, value);
  }

  private Object set(byte[][] a, Binary k, Item i) {
    arity(a, 3, 9);
    boolean nx = false, xx = false, keep = false, ret = false;
    long end = 0;
    for (int j = 3; j < a.length; j++)
      switch (option(a[j])) {
        case "NX" -> nx = true;
        case "XX" -> xx = true;
        case "GET" -> ret = true;
        case "KEEPTTL" -> keep = true;
        case "EX", "PX", "EXAT", "PXAT" -> {
          require(end == 0 && j + 1 < a.length, SYNTAX);
          end = expiry(option(a[j]), a[++j], true);
        }
        default -> throw new IllegalArgumentException(SYNTAX);
      }
    require(!(nx && xx || keep && end != 0), SYNTAX);
    byte[] before = ret && i != null ? string(i).clone() : null;
    if (nx && i != null || xx && i == null) return before;
    store(k, "string", a[2].clone(), keep && i != null ? i.end : end);
    return ret ? before : "OK";
  }

  private byte[] string(Item i) {
    if (i == null) return Binary.EMPTY.data;
    require(i.type.equals("string"), WRONG);
    return (byte[]) i.data;
  }

  private byte[] read(Item i) {
    if (i == null) {
      misses++;
      return null;
    }
    byte[] b = string(i);
    hits++;
    touch(i);
    return b.clone();
  }

  private Object multi(String cmd, byte[][] a) {
    arity(a, 2, Integer.MAX_VALUE);
    if (cmd.equals("MSET")) {
      require(a.length % 2 == 1, SYNTAX);
      Map<Binary, Item> batch = new LinkedHashMap<>();
      for (int j = 1; j < a.length; j += 2) {
        var k = key(a[j]).copy();
        batch.put(k, new Item(k, "string", a[j + 1].clone(), 0));
      }
      commit(batch);
      return "OK";
    }
    for (int j = 1; j < a.length; j++) key(a[j]);
    long count = 0, total = 0;
    Object[] out = cmd.equals("MGET") ? new Object[a.length - 1] : null;
    for (int j = 1; j < a.length; j++) {
      Item i = get(key(a[j]));
      if (i != null) count++;
      if (out != null) {
        if (i != null && !i.type.equals("string")) continue;
        if (i != null) total += i.length;
        require(total <= 4L * MAX, "ERR response too large");
        out[j - 1] = read(i);
      } else if (i != null) {
        if (cmd.equals("DEL") || cmd.equals("UNLINK")) remove(i, "deleted");
        else if (cmd.equals("TOUCH")) touch(i);
      }
    }
    return out != null ? out : count;
  }

  public Object execute(byte[][] a) {
    now = clock.getAsLong();
    try {
      require(a.length > 0 && a[0] != null && a[0].length <= 64, "ERR invalid command");
      for (byte[] b : a) require(b != null && b.length <= MAX, "ERR invalid argument");
      String cmd = option(a[0]);
      switch (cmd) {
        case "PING":
          arity(a, 1, 2);
          return a.length == 2 ? a[1].clone() : "PONG";
        case "ECHO":
          exact(a, 2);
          return a[1].clone();
        case "TIME":
          exact(a, 1);
          return new Object[] {bytes(now / 1000), bytes(now % 1000 * 1000)};
        case "SELECT":
          exact(a, 2);
          require(integer(a[1]) == 0, "ERR DB index is out of range");
          return "OK";
        case "DBSIZE":
          exact(a, 1);
          tick();
          return (long) order.size();
        case "SCAN":
          return scan(a);
        case "DEL", "UNLINK", "EXISTS", "TOUCH", "MGET", "MSET":
          return multi(cmd, a);
        case "INFO":
          exact(a, 1);
          return bytes(
              "# Memory\r\nused_memory:"
                  + charged
                  + "\r\n# Keyspace\r\ndb0:keys="
                  + order.size()
                  + ",expires="
                  + timers.size()
                  + "\r\n");
      }
      arity(a, 2, Integer.MAX_VALUE);
      Binary k = key(a[1]);
      Item i = get(k);
      long end = i == null ? 0 : i.end;
      switch (cmd) {
        case "TYPE":
          exact(a, 2);
          return i == null ? "none" : i.type;
        case "TTL", "PTTL", "EXPIRETIME", "PEXPIRETIME":
          exact(a, 2);
          if (i == null) return -2L;
          if (end == 0) return -1L;
          long t = cmd.endsWith("TTL") ? end - now : end;
          return cmd.startsWith("P") ? t : t / 1000 + (t % 1000 >= 500 ? 1 : 0);
        case "PERSIST":
          exact(a, 2);
          if (end == 0) return 0L;
          deadline(i, 0);
          return 1L;
        case "EXPIRE", "PEXPIRE", "EXPIREAT", "PEXPIREAT":
          exact(a, 3);
          long exp =
              expiry(
                  (cmd.startsWith("P") ? "PX" : "EX") + (cmd.endsWith("AT") ? "AT" : ""),
                  a[2],
                  false);
          if (i == null) return 0L;
          if (exp <= now) remove(i, "deleted");
          else deadline(i, exp);
          return 1L;
        case "SET":
          return set(a, k, i);
        case "SETEX", "PSETEX":
          exact(a, 4);
          store(k, "string", a[3].clone(), expiry(cmd.equals("SETEX") ? "EX" : "PX", a[2], true));
          return "OK";
        case "SETNX":
          exact(a, 3);
          if (i != null) return 0L;
          store(k, "string", a[2].clone(), 0);
          return 1L;
        case "GETEX":
          {
            arity(a, 2, 4);
            if (a.length == 2) return read(i);
            String opt = option(a[2]);
            require(
                a.length == 3
                    ? opt.equals("PERSIST")
                    : Set.of("EX", "PX", "EXAT", "PXAT").contains(opt),
                SYNTAX);
            long until = a.length == 3 ? 0 : expiry(opt, a[3], true);
            byte[] original = read(i);
            if (i != null) deadline(i, until);
            return original;
          }
        case "GET", "GETSET", "GETDEL":
          exact(a, cmd.equals("GETSET") ? 3 : 2);
          byte[] old = read(i);
          if (cmd.equals("GETSET")) store(k, "string", a[2].clone(), 0);
          if (cmd.equals("GETDEL") && i != null) remove(i, "deleted");
          return old;
        case "STRLEN":
          exact(a, 2);
          return (long) string(i).length;
        case "INCR", "DECR", "INCRBY", "DECRBY":
          exact(a, cmd.endsWith("BY") ? 3 : 2);
          long x = i == null ? 0 : integer(string(i)), delta = a.length == 3 ? integer(a[2]) : 1;
          long next = cmd.startsWith("D") ? Math.subtractExact(x, delta) : Math.addExact(x, delta);
          store(k, "string", bytes(next), end);
          return next;
        case "INCRBYFLOAT":
          exact(a, 3);
          var sum = decimal(a[2]).add(i == null ? BigDecimal.ZERO : decimal(string(i)));
          require(
              Double.isFinite(sum.doubleValue()), "ERR increment would produce NaN or Infinity");
          byte[] val = bytes(sum.stripTrailingZeros().toPlainString());
          store(k, "string", val, end);
          return val.clone();
        case "GETRANGE":
          exact(a, 4);
          byte[] b = string(i);
          int start = start(integer(a[2]), b.length), stop = stop(integer(a[3]), b.length);
          return Arrays.copyOfRange(b, start, Math.max(start, stop));
        case "SETRANGE", "APPEND":
          {
            exact(a, cmd.equals("APPEND") ? 3 : 4);
            byte[] src = string(i), suffix = a[a.length - 1];
            long offset = a.length == 3 ? src.length : integer(a[2]);
            require(offset >= 0 && offset <= MAX - suffix.length, "ERR offset out of range");
            if (a.length == 4 && suffix.length == 0) return (long) src.length;
            byte[] dst = Arrays.copyOf(src, Math.max(src.length, (int) offset + suffix.length));
            System.arraycopy(suffix, 0, dst, (int) offset, suffix.length);
            store(k, "string", dst, end);
            return (long) dst.length;
          }
        case "GETBIT", "SETBIT", "BITCOUNT":
          {
            exact(a, cmd.equals("BITCOUNT") ? 2 : cmd.equals("GETBIT") ? 3 : 4);
            byte[] src = string(i);
            if (a.length == 2) {
              long n = 0;
              for (byte v : src) n += Integer.bitCount(v & 255);
              return n;
            }
            long offset = integer(a[2]);
            require(offset >= 0 && offset < MAX * 8L, "ERR bit offset out of range");
            int index = (int) offset / 8, mask = 128 >> ((int) offset % 8);
            long bit = index < src.length && (src[index] & mask) != 0 ? 1 : 0;
            if (a.length == 4) {
              long valBit = integer(a[3]);
              require(valBit == 0 || valBit == 1, INTEGER);
              byte[] dst = Arrays.copyOf(src, Math.max(src.length, index + 1));
              if (bit != valBit) dst[index] ^= (byte) mask;
              store(k, "string", dst, end);
            }
            return bit;
          }
        case "RENAME", "RENAMENX", "COPY":
          {
            boolean copy = cmd.equals("COPY");
            arity(a, 3, copy ? 4 : 3);
            require(a.length == 3 || option(a[3]).equals("REPLACE"), SYNTAX);
            Binary target = key(a[2]).copy();
            if (copy && i == null) return 0L;
            require(i != null, "ERR no such key");
            if (k.equals(target)) {
              require(!copy, "ERR source and destination objects are the same");
              return cmd.equals("RENAME") ? "OK" : 0L;
            }
            if (get(target) != null && !cmd.equals("RENAME") && a.length == 3) return 0L;
            var updates = new LinkedHashMap<Binary, Item>();
            if (!copy) updates.put(k, null);
            updates.put(target, new Item(target, i.type, i.data, end));
            commit(updates);
            return cmd.equals("RENAME") ? "OK" : 1L;
          }
        case "OM.TRACK", "OM.HISTORY", "OM.GETAT", "OM.RESTOREVERSION":
          return revisions(cmd, a, k, i);
        case "OM.LIMIT":
          {
            exact(a, 5);
            require(i == null || i.type.equals("limiter"), WRONG);
            var result = Limiter.apply(a, i == null ? null : (byte[]) i.data, now);
            if (result.allowed() == 1)
              store(k, "limiter", result.state(), Math.addExact(now, result.ttl()));
            return new Object[] {result.allowed(), result.remaining(), result.retry()};
          }
        case "OM.EXPLAIN":
          exact(a, 2);
          return i == null
              ? null
              : new Object[] {
                bytes("type"),
                bytes(i.type),
                bytes("payload"),
                i.length,
                bytes("estimated"),
                i.weight,
                bytes("created"),
                i.created,
                bytes("lastAccess"),
                i.last,
                bytes("pttl"),
                i.ttl(now),
                bytes("frequency"),
                i.frequency,
                bytes("shard"),
                0L,
                bytes("compressed"),
                0L,
                bytes("policy"),
                bytes(policy)
              };
        default:
          return collection(cmd, a, k, i);
      }
    } catch (ArithmeticException e) {
      return new Resp.Error("ERR increment or decrement would overflow");
    } catch (IllegalArgumentException e) {
      return new Resp.Error(e.getMessage());
    }
  }

  static BigDecimal decimal(byte[] b) {
    try {
      require(b.length <= 1024, "ERR value is not a valid float");
      var value = new BigDecimal(text(b));
      require(Math.abs((long) value.scale()) <= 1024, "ERR value is not a valid float");
      return value;
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("ERR value is not a valid float");
    }
  }

  static int start(long x, int size) {
    return (int) Math.clamp(x < 0 ? size + x : x, 0L, size);
  }

  static int stop(long x, int size) {
    return x >= size ? size : (int) Math.max(0, (x < 0 ? size + x : x) + 1);
  }

  public void writeSnapshot(DataOutput out) throws IOException {
    out.writeInt(order.size());
    for (Item i : order.values()) writeRecord(i.key, i, out);
  }

  public void writeEntry(byte[] key, DataOutput out) throws IOException {
    Binary k = key(key);
    writeRecord(k, table.get(k), out);
  }

  private static void putBytes(DataOutput out, byte[] b) throws IOException {
    out.writeInt(b.length);
    out.write(b);
  }

  private void writeRecord(Binary k, Item i, DataOutput out) throws IOException {
    putBytes(out, k.data);
    out.writeUTF(i == null ? "none" : i.type);
    if (i == null) return;
    out.writeLong(i.end);
    if (i.data instanceof byte[] s) putBytes(out, s);
    else {
      Bucket b = (Bucket) i.data;
      out.writeInt(b.size());
      for (var e : b.entrySet()) {
        putBytes(out, e.getKey().data);
        putBytes(out, e.getValue().data);
      }
    }
  }

  private static byte[] readBytes(DataInput in, int limit) throws IOException {
    int size = in.readInt();
    if (size < 0 || size > limit) throw new IOException("Bad record length");
    byte[] b = new byte[size];
    in.readFully(b);
    return b;
  }

  public void readSnapshot(DataInput in) throws IOException {
    int count = in.readInt();
    if (count < 0 || !order.isEmpty()) throw new IOException("Invalid snapshot or nonempty target");
    for (int j = 0; j < count; j++) readEntry(in);
  }

  public void readEntry(DataInput in) throws IOException {
    now = clock.getAsLong();
    Binary k = key(readBytes(in, MAX_KEY));
    String type = in.readUTF();
    Item old = get(k);
    if (type.equals("none")) {
      if (old != null) remove(old, "deleted");
      return;
    }
    long end = in.readLong();
    Object data;
    if (type.equals("string") || type.equals("limiter")) data = readBytes(in, MAX);
    else {
      if (!Set.of("list", "set", "hash", "zset").contains(type))
        throw new IOException("Unknown type");
      Bucket b = new Bucket();
      int count = in.readInt(), left = MAX;
      if (count < 1 || count > 16384) throw new IOException("Bad collection length");
      for (int j = 0; j < count; j++) {
        Binary field = new Binary(readBytes(in, type.equals("list") ? 5 : left));
        if (!type.equals("list")) left -= field.data.length;
        Binary value = new Binary(readBytes(in, left));
        left -= value.data.length;
        if (b.put(field, value) != null) throw new IOException("Duplicate field");
      }
      data = b;
    }
    if (end != 0 && end <= now) {
      if (old != null) remove(old, "expired");
      return;
    }
    Item next = new Item(k, type, data, end);
    if (charged + next.weight - (old == null ? 0 : old.weight) > maxBytes)
      throw new IOException("Increase max memory for recovery");
    commit(Map.of(k, next));
  }

  private Object collection(String cmd, byte[][] a, Binary k, Item i) {
    String type =
        switch (cmd) {
          case "LPUSH",
              "RPUSH",
              "LPOP",
              "RPOP",
              "LLEN",
              "LINDEX",
              "LRANGE",
              "LSET",
              "LTRIM",
              "LREM" ->
              "list";
          case "HSET",
              "HDEL",
              "HGET",
              "HGETALL",
              "HMGET",
              "HEXISTS",
              "HLEN",
              "HKEYS",
              "HVALS",
              "HINCRBY" ->
              "hash";
          case "SADD", "SREM", "SMEMBERS", "SISMEMBER", "SCARD", "SPOP", "SRANDMEMBER" -> "set";
          case "ZADD",
              "ZREM",
              "ZRANGE",
              "ZREVRANGE",
              "ZSCORE",
              "ZRANK",
              "ZCARD",
              "ZCOUNT",
              "ZINCRBY",
              "ZPOPMIN",
              "ZPOPMAX" ->
              "zset";
          default -> throw new IllegalArgumentException("ERR unknown command");
        };
    require(i == null || i.type.equals(type), WRONG);
    Bucket b = new Bucket();
    if (i != null) b.putAll((Bucket) i.data);
    Object result;
    switch (cmd) {
      case "HLEN", "SCARD", "LLEN", "ZCARD":
        exact(a, 2);
        return (long) b.size();
      case "SISMEMBER", "HEXISTS":
        exact(a, 3);
        return b.containsKey(new Binary(a[2])) ? 1L : 0L;
      case "HGET", "ZSCORE":
        {
          exact(a, 3);
          Binary found = b.get(new Binary(a[2]));
          return found == null ? null : found.data.clone();
        }
      case "HMGET":
        {
          arity(a, 3, 4096);
          Object[] out = new Object[a.length - 2];
          int size = 0;
          for (int j = 2; j < a.length; j++) {
            var v = b.get(new Binary(a[j]));
            if (v != null) {
              size += v.data.length;
              require(size <= 4 * MAX, "ERR response too large");
              out[j - 2] = v.data.clone();
            }
          }
          return out;
        }
      case "HKEYS", "HVALS", "HGETALL", "SMEMBERS":
        {
          exact(a, 2);
          List<byte[]> out = new ArrayList<>();
          b.forEach(
              (field, v) -> {
                if (!cmd.equals("HVALS")) out.add(field.data.clone());
                if (cmd.equals("HVALS") || cmd.equals("HGETALL")) out.add(v.data.clone());
              });
          return out.toArray();
        }
      case "HSET", "SADD", "ZADD":
        {
          int step = cmd.equals("SADD") ? 1 : 2;
          require(a.length >= 2 + step && a.length % step == 0, SYNTAX);
          long old = b.size();
          for (int j = 2; j < a.length; j += step) {
            if (cmd.equals("ZADD")) b.put(new Binary(a[j + 1].clone()), score(decimal(a[j])));
            else
              b.put(
                  new Binary(a[j].clone()),
                  step == 1 ? Binary.EMPTY : new Binary(a[j + 1].clone()));
          }
          result = b.size() - old;
          break;
        }
      case "HINCRBY":
        {
          exact(a, 4);
          Binary field = new Binary(a[2].clone());
          Binary v = b.get(field);
          result = Math.addExact(v == null ? 0 : integer(v.data), integer(a[3]));
          b.put(field, new Binary(bytes(result)));
          break;
        }
      case "ZINCRBY":
        {
          exact(a, 4);
          Binary member = new Binary(a[3].clone());
          Binary v = b.get(member);
          Binary updated = score(decimal(a[2]).add(v == null ? BigDecimal.ZERO : decimal(v.data)));
          b.put(member, updated);
          result = updated.data.clone();
          break;
        }
      case "HDEL", "SREM", "ZREM":
        {
          arity(a, 3, 4096);
          long old = b.size();
          for (int j = 2; j < a.length; j++) b.remove(new Binary(a[j]));
          result = old - b.size();
          if (b.size() == old) return 0L;
          break;
        }
      case "SPOP", "SRANDMEMBER":
        {
          exact(a, 2);
          if (b.isEmpty()) return null;
          Binary member =
              new ArrayList<>(b.keySet())
                  .get(java.util.concurrent.ThreadLocalRandom.current().nextInt(b.size()));
          result = member.data.clone();
          if (cmd.equals("SRANDMEMBER")) return result;
          b.remove(member);
          break;
        }
      case "ZRANGE", "ZREVRANGE", "ZRANK", "ZCOUNT", "ZPOPMIN", "ZPOPMAX":
        {
          List<Binary> members = new ArrayList<>(b.keySet());
          var scores = new HashMap<Binary, BigDecimal>();
          b.forEach((member, v) -> scores.put(member, decimal(v.data)));
          members.sort(
              Comparator.comparing((Binary m) -> scores.get(m))
                  .thenComparing(Comparator.naturalOrder()));
          if (cmd.equals("ZREVRANGE") || cmd.equals("ZPOPMAX")) Collections.reverse(members);
          if (cmd.equals("ZRANK")) {
            exact(a, 3);
            long pos = members.indexOf(new Binary(a[2]));
            return pos < 0 ? null : pos;
          }
          if (cmd.equals("ZCOUNT")) {
            exact(a, 4);
            var from = decimal(a[2]);
            var to = decimal(a[3]);
            return scores.values().stream()
                .filter(v -> v.compareTo(from) >= 0 && v.compareTo(to) <= 0)
                .count();
          }
          boolean pop = cmd.startsWith("ZPOP");
          arity(a, pop ? 2 : 4, pop ? 2 : 5);
          require(a.length != 5 || option(a[4]).equals("WITHSCORES"), SYNTAX);
          int start = pop ? 0 : start(integer(a[2]), b.size());
          int stop = pop ? 1 : stop(integer(a[3]), b.size());
          var out = new ArrayList<byte[]>();
          for (int j = start; j < stop && j < members.size(); j++) {
            Binary member = members.get(j);
            out.add(member.data.clone());
            if (pop || a.length == 5) out.add(b.get(member).data.clone());
            if (pop) b.remove(member);
          }
          result = out.toArray();
          if (!pop || out.isEmpty()) return result;
          break;
        }
      default:
        {
          ArrayList<Binary> list = new ArrayList<>(b.values());
          int n = list.size();
          switch (cmd) {
            case "LPUSH", "RPUSH":
              arity(a, 3, 4096);
              var added = new ArrayList<Binary>();
              for (int j = 2; j < a.length; j++) added.add(new Binary(a[j].clone()));
              if (cmd.equals("LPUSH")) {
                Collections.reverse(added);
                list.addAll(0, added);
              } else list.addAll(added);
              result = (long) list.size();
              break;
            case "LPOP", "RPOP":
              exact(a, 2);
              if (n == 0) return null;
              result = list.remove(cmd.equals("LPOP") ? 0 : n - 1).data.clone();
              break;
            case "LINDEX", "LSET":
              {
                exact(a, cmd.equals("LSET") ? 4 : 3);
                long pos = integer(a[2]);
                if (pos < 0) pos += n;
                if (cmd.equals("LINDEX"))
                  return pos < 0 || pos >= n ? null : list.get((int) pos).data.clone();
                require(n > 0, "ERR no such key");
                require(pos >= 0 && pos < n, "ERR index out of range");
                list.set((int) pos, new Binary(a[3].clone()));
                result = "OK";
                break;
              }
            case "LREM":
              {
                exact(a, 4);
                long count = integer(a[2]);
                if (count < 0) Collections.reverse(list);
                long left = count == 0 || count == Long.MIN_VALUE ? n : Math.abs(count);
                Binary target = new Binary(a[3]);
                var keep = new ArrayList<Binary>();
                for (Binary value : list) {
                  if (left > 0 && value.equals(target)) left--;
                  else keep.add(value);
                }
                list = keep;
                if (count < 0) Collections.reverse(list);
                result = (long) n - list.size();
                if (n == list.size()) return 0L;
                break;
              }
            default:
              {
                exact(a, 4);
                int start = start(integer(a[2]), n), stop = stop(integer(a[3]), n);
                var sub = list.subList(start, Math.max(start, stop));
                if (cmd.equals("LRANGE")) return sub.stream().map(x -> x.data.clone()).toArray();
                list = new ArrayList<>(sub);
                result = "OK";
              }
          }
          b.clear();
          for (Binary value : list) b.put(new Binary(bytes(b.size())), value);
        }
    }
    if (!b.isEmpty()) store(k, type, b, i == null ? 0 : i.end);
    else if (i != null) remove(i, "deleted");
    return result;
  }

  private static Binary score(BigDecimal value) {
    require(Double.isFinite(value.doubleValue()), "ERR invalid score");
    return new Binary(bytes(value.stripTrailingZeros().toPlainString()));
  }
}
