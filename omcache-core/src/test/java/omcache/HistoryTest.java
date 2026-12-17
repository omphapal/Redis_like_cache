package omcache;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class HistoryTest {
  long now = 10000;
  Engine engine = new Engine(1 << 20, "noeviction", true, () -> now);

  Object run(String text) {
    return engine.execute(
        Arrays.stream(text.split(" ")).map(String::getBytes).toArray(byte[][]::new));
  }

  @Test
  void explicitAndBounded() {
    assertInstanceOf(Resp.Error.class, run("OM.HISTORY a"));
    run("SET a old");
    run("OM.TRACK a ON");
    now += 100;
    run("SET a new PX 500");
    var rows = (Object[]) run("OM.HISTORY a");
    assertEquals(2, rows.length);
    long id = (long) ((Object[]) rows[1])[0];
    assertArrayEquals("old".getBytes(), (byte[]) run("OM.GETAT a 10001"));
    assertEquals("OK", run("OM.RESTOREVERSION a " + id));
    assertArrayEquals("old".getBytes(), (byte[]) run("GET a"));
    assertEquals(500L, run("PTTL a"));
    now += 600;
    engine.tick();
    assertNull(run("OM.GETAT a " + now));
    for (int i = 0; i < 24; i++) run("SET a " + i);
    assertEquals(16, ((Object[]) run("OM.HISTORY a")).length);
    run("OM.TRACK a OFF");
    assertInstanceOf(Resp.Error.class, run("OM.HISTORY a"));
  }

  @Test
  void preview() {
    run("HSET h city Pune state Maharashtra");
    var m = engine.inspect("h".getBytes(), 8);
    assertEquals(true, m.get("truncated"));
    assertEquals(1, ((List<?>) m.get("members")).size());
    assertEquals(2, m.get("count"));
  }
}
