package omcache;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class LimiterTest {
  @Test
  void budgetsAndIsolation() {
    for (String mode : new String[] {"FIXED", "SLIDING", "TOKEN", "LEAKY"}) {
      AtomicLong clock = new AtomicLong(10000);
      var db = new Engine(100000, "noeviction", false, clock::get);
      var request =
          new byte[][] {
            "OM.LIMIT".getBytes(),
            "app".getBytes(),
            mode.getBytes(),
            "2".getBytes(),
            "1000".getBytes()
          };
      assertArrayEquals(new Object[] {1L, 1L, 0L}, (Object[]) db.execute(request));
      assertArrayEquals(new Object[] {1L, 0L, 0L}, (Object[]) db.execute(request));
      boolean bucket = mode.equals("TOKEN") || mode.equals("LEAKY");
      assertArrayEquals(
          new Object[] {0L, 0L, bucket ? 500L : 1000L}, (Object[]) db.execute(request));
      assertInstanceOf(
          Resp.Error.class, db.execute(new byte[][] {"GET".getBytes(), "app".getBytes()}));
      clock.addAndGet(500);
      assertEquals(bucket ? 1L : 0L, ((Object[]) db.execute(request))[0]);
      clock.addAndGet(1100);
      assertArrayEquals(new Object[] {1L, 1L, 0L}, (Object[]) db.execute(request));
      request[3] = "4".getBytes();
      assertInstanceOf(Resp.Error.class, db.execute(request));
    }
  }
}
