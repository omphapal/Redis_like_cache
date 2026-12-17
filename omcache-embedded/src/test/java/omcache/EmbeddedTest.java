package omcache;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;

@Timeout(10)
class EmbeddedTest {
  private static final Duration TTL = Duration.ofMinutes(1);

  @Test
  void concurrentMissCoalescesAndPreservesEmptyValues() throws Exception {
    try (var cache = OmCache.builder().build();
        var jobs = Executors.newVirtualThreadPerTaskExecutor()) {
      var calls = new AtomicInteger();
      List<Future<String>> values = new ArrayList<>();
      for (int i = 0; i < 64; i++)
        values.add(
            jobs.submit(
                () ->
                    cache.getOrLoad(
                        "k",
                        TTL,
                        () -> {
                          calls.incrementAndGet();
                          return "";
                        })));
      for (var v : values) assertEquals("", v.get());
      assertEquals(1, calls.get());
      cache.set("k", "Omkar");
      assertEquals("Omkar", cache.get("k"));
    }
  }

  @Test
  void negativeResultsAndTags() {
    try (var cache = OmCache.builder().negativeTtl(TTL).build()) {
      assertNull(cache.getOrLoad("x", TTL, () -> null));
      assertNull(cache.getOrLoad("x", TTL, () -> fail("cached miss")));
      cache.put("x", "1", Set.of("a", "b"));
      cache.put("y", "2", Set.of("b"));
      cache.set("z", "3");
      assertEquals(2, cache.invalidateTag("b"));
      assertNull(cache.get("x"));
      assertNull(cache.get("y"));
      assertEquals("3", cache.get("z"));
    }
  }

  @Test
  void refreshCannotOverwriteNewerWrite() throws Exception {
    try (var cache = OmCache.builder().refreshAhead(TTL).staleWhileRevalidate(TTL).build()) {
      assertEquals("old", cache.getOrLoad("k", TTL, () -> "old"));
      var started = new CountDownLatch(1);
      var finished = new CountDownLatch(1);
      assertEquals(
          "old",
          cache.getOrLoad(
              "k",
              TTL,
              () -> {
                started.countDown();
                try {
                  Thread.sleep(3000);
                } catch (InterruptedException ignored) {
                }
                finished.countDown();
                return "outdated";
              }));
      assertTrue(started.await(2, TimeUnit.SECONDS));
      cache.set("k", "manual");
      assertTrue(finished.await(2, TimeUnit.SECONDS));
      assertEquals("manual", cache.get("k"));
    }
  }

  @Test
  void failedOrTimedOutLoadsCanBeRetried() {
    try (var cache = OmCache.builder().loaderTimeout(Duration.ofMillis(250)).build()) {
      var failure =
          assertThrows(
              CompletionException.class,
              () ->
                  cache.getOrLoad(
                      "k",
                      TTL,
                      () -> {
                        try {
                          Thread.sleep(3000);
                        } catch (InterruptedException ignored) {
                        }
                        return "late";
                      }));
      assertInstanceOf(TimeoutException.class, failure.getCause());
      assertThrows(
          CompletionException.class,
          () ->
              cache.getOrLoad(
                  "k",
                  TTL,
                  () -> {
                    throw new IllegalStateException();
                  }));
      assertEquals("retry", cache.getOrLoad("k", TTL, () -> "retry"));
    }
  }
}
