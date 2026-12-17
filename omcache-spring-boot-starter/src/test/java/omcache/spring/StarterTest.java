package omcache.spring;

import static org.junit.jupiter.api.Assertions.*;

import example.ExampleApplication;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.actuate.health.*;

@Timeout(30)
class StarterTest {
  @Test
  void startsBootAndInterceptsAnnotatedMethods() {
    String mode = System.getProperty("it.port") == null ? "embedded" : "remote";
    try (var context =
        SpringApplication.run(
            ExampleApplication.class,
            "--spring.main.banner-mode=off",
            "--omcache.mode=" + mode,
            "--omcache.prefix=it-" + UUID.randomUUID(),
            "--omcache.port=" + System.getProperty("it.port", "6380"))) {
      var manager = context.getBean(OmCacheManager.class);
      var catalog = context.getBean(ExampleApplication.Catalog.class);
      assertEquals("Product 101 (load 1)", catalog.find(101));
      assertEquals("Product 101 (load 1)", catalog.find(101));
      catalog.update(101, "New");
      assertEquals("New", catalog.find(101));
      catalog.remove(101);
      assertEquals("Product 101 (load 2)", catalog.find(101));
      catalog.clear();
      assertEquals("Product 101 (load 3)", catalog.find(101));
      assertTrue(manager.statistics().get("hits") >= 2);
      assertEquals(
          Status.UP,
          context.getBean("omCacheHealthIndicator", HealthIndicator.class).health().getStatus());
    }
  }

  @Test
  void ttlAndSerialization() throws Exception {
    var p =
        new OmCacheProperties(
            OmCacheProperties.Mode.EMBEDDED,
            Duration.ofMillis(300),
            8,
            6380,
            2,
            Duration.ofSeconds(1),
            "test");
    try (var manager = new OmCacheManager(p)) {
      var region = manager.getCache("a");
      assertNull(region.putIfAbsent("k", null));
      assertNull(region.putIfAbsent("k", "changed").get());
      region.put("k", "text");
      region.put(1L, true);
      region.put(1, 42);
      assertEquals(true, region.get(1L).get());
      assertEquals(42, region.get(1).get());
      assertEquals("text", region.putIfAbsent("k", "new").get());
      assertThrows(IllegalArgumentException.class, () -> region.put("a", new Object()));
      long end = System.nanoTime() + Duration.ofSeconds(3).toNanos();
      while (region.get("k") != null && System.nanoTime() < end) Thread.sleep(10);
      assertNull(region.get("k"));
    }
  }
}
