package omcache;

import static omcache.Engine.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class EngineTest {
  AtomicLong now = new AtomicLong(1000);
  Engine db = new Engine(32 << 20, "noeviction", true, now::get);

  Object run(String s) {
    return db.execute(Arrays.stream(s.split(" ")).map(Engine::bytes).toArray(byte[][]::new));
  }

  String read(String s) {
    return text((byte[]) run(s));
  }

  @Test
  void expiry() {
    assertEquals("OK", run("SET k v PX 3"));
    assertEquals(3L, run("PTTL k"));
    assertNull(run("SET k fail NX"));
    assertNull(run("SET n fail XX"));
    assertInstanceOf(Resp.Error.class, run("SET k fail PX 0"));
    assertInstanceOf(Resp.Error.class, run("SET k fail NX XX"));
    assertEquals("v", read("GET k"));
    now.addAndGet(2);
    run("SET k replacement");
    now.addAndGet(2);
    db.tick();
    assertEquals("replacement", read("GET k"));
    assertEquals(-1L, run("PTTL k"));
    run("PEXPIRE k 5");
    now.addAndGet(5);
    db.tick();
    assertNull(run("GET k"));
    assertEquals(-2L, run("PTTL k"));
    assertTrue(db.inspect(bytes("k"), 2).containsKey("cause"));
    assertEquals(0L, run("DEL k"));
  }

  @Test
  void binaryAndOverflow() {
    byte[] k = {-1, 0, 13, 10};
    db.execute(new byte[][] {bytes("SET"), k, k});
    k[0] = 5;
    byte[] key = {-1, 0, 13, 10};
    assertArrayEquals(key, (byte[]) db.execute(new byte[][] {bytes("GET"), key}));
    run("SET n " + Long.MAX_VALUE);
    assertInstanceOf(Resp.Error.class, run("INCR n"));
    assertEquals("" + Long.MAX_VALUE, read("GET n"));
    run("SET n " + Long.MIN_VALUE);
    assertInstanceOf(Resp.Error.class, run("DECR n"));
    assertEquals("" + Long.MIN_VALUE, read("GET n"));
  }

  @Test
  void randomizedReference() {
    int seed = 1703;
    Random r = new Random(seed);
    Map<String, String> model = new HashMap<>();
    for (int j = 0; j < 25000; j++) {
      String k = "key:" + r.nextInt(4000);
      switch (r.nextInt(4)) {
        case 0 ->
            assertEquals(model.remove(k) == null ? 0L : 1L, run("DEL " + k), "seed 1703 at " + j);
        case 1 ->
            assertArrayEquals(
                model.containsKey(k) ? bytes(model.get(k)) : null,
                (byte[]) run("GET " + k),
                "seed 1703 at " + j);
        default -> {
          model.put(k, "" + j);
          assertEquals("OK", run("SET " + k + " " + j));
        }
      }
    }
    Set<String> keys = new HashSet<>();
    String cursor = "0";
    do {
      Object[] page = (Object[]) run("SCAN " + cursor + " COUNT 31 MATCH key:[0-9]* TYPE string");
      cursor = text((byte[]) page[0]);
      for (Object key : (Object[]) page[1]) keys.add(text((byte[]) key));
    } while (!cursor.equals("0"));
    assertEquals(model.keySet(), keys);
  }

  @Test
  void memory() {
    db = new Engine(800, "allkeys-lru", true, now::get);
    run("MSET a x b y");
    run("GET a");
    run("SET c z");
    assertNull(run("GET b"));
    assertEquals("x", read("GET a"));
    assertInstanceOf(Resp.Error.class, run("MSET a q c q d q"));
    assertEquals("z", read("GET c"));
    assertEquals("x", read("GET a"));
  }

  @Test
  void recovery() throws Exception {
    run("SET k v PX 5");
    run("SET y value");
    var out = new ByteArrayOutputStream();
    db.writeSnapshot(new DataOutputStream(out));
    db = new Engine(10000, "noeviction", true, now::get);
    now.addAndGet(6);
    db.readSnapshot(new DataInputStream(new ByteArrayInputStream(out.toByteArray())));
    assertNull(run("GET k"));
    assertEquals("value", read("GET y"));
  }

  @Test
  void collections() throws Exception {
    assertEquals(3L, run("LPUSH l x a b"));
    assertArrayEquals(new Object[] {bytes("b"), bytes("a")}, (Object[]) run("LRANGE l 0 -2"));
    assertEquals("x", read("RPOP l"));
    assertEquals(1L, run("LREM l -1 b"));
    assertEquals("a", read("LINDEX l -1"));
    assertEquals(1L, run("HSET h a 2"));
    assertEquals(3L, run("HINCRBY h a 1"));
    assertArrayEquals(new Object[] {bytes(3), null}, (Object[]) run("HMGET h a b"));
    assertEquals(2L, run("SADD s z z x"));
    assertEquals(1L, run("SISMEMBER s x"));
    assertEquals(3L, run("ZADD z 2 beta 2 alpha 0 gamma"));
    assertEquals(1L, run("ZRANK z alpha"));
    assertEquals("2.25", read("ZINCRBY z 2.25 gamma"));
    assertArrayEquals(
        new Object[] {bytes("alpha"), bytes("beta"), bytes("gamma")},
        (Object[]) run("ZRANGE z 0 -1"));
    assertInstanceOf(Resp.Error.class, run("GET h"));
    assertInstanceOf(Resp.Error.class, run("ZADD z 1 insert abc bad"));
    assertEquals(3L, run("ZCARD z"));
    var out = new ByteArrayOutputStream();
    db.writeSnapshot(new DataOutputStream(out));
    db = new Engine(10000, "noeviction", true, now::get);
    db.readSnapshot(new DataInputStream(new ByteArrayInputStream(out.toByteArray())));
    assertEquals("3", read("HGET h a"));
    assertEquals("a", read("LPOP l"));
    assertEquals("none", run("TYPE l"));
    assertEquals(2L, run("SCARD s"));
    assertEquals(2L, run("ZRANK z gamma"));
  }

  @Test
  void strings() {
    run("SET k 100 PX 300");
    assertEquals(101L, run("INCR k"));
    assertEquals(300L, run("PTTL k"));
    assertEquals("OK", run("SET k value KEEPTTL"));
    assertEquals(300L, run("PTTL k"));
    assertEquals("value", read("GETEX k PERSIST"));
    assertEquals(-1L, run("PTTL k"));
    assertEquals(6L, run("APPEND k !"));
    assertEquals(6L, run("SETRANGE k 0 V"));
    assertEquals("Val", read("GETRANGE k 0 2"));
    assertEquals(1L, run("COPY k x"));
    assertEquals("Value!", read("GETDEL x"));
    assertEquals("OK", run("RENAME k y"));
    assertEquals(0L, run("EXISTS k"));
    assertEquals(0L, run("SETBIT bit 9 1"));
    assertEquals(1L, run("GETBIT bit 9"));
    assertEquals(1L, run("BITCOUNT bit"));
  }

  @Test
  void mutationHook() {
    List<String> keys = new ArrayList<>();
    db.onChange = k -> keys.add(text(k));
    run("SET a v PX 1");
    now.incrementAndGet();
    db.tick();
    run("SET a z");
    run("DEL a");
    assertEquals(List.of("a", "a", "a", "a"), keys);
  }
}
