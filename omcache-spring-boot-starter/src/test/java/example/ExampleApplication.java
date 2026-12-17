package example;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.*;
import org.springframework.cache.annotation.*;
import org.springframework.context.annotation.Bean;

@SpringBootConfiguration
@EnableAutoConfiguration
@EnableCaching
public class ExampleApplication {
  public static class Catalog {
    private final AtomicInteger loads = new AtomicInteger();

    @Cacheable(value = "products", sync = true)
    public String find(int id) {
      return "Product " + id + " (load " + loads.incrementAndGet() + ")";
    }

    @CachePut(value = "products", key = "#p0")
    public String update(int id, String label) {
      return label;
    }

    @CacheEvict("products")
    public void remove(int id) {}

    @CacheEvict(value = "products", allEntries = true)
    public void clear() {}
  }

  @Bean
  Catalog catalog() {
    return new Catalog();
  }

  public static void main(String[] args) {
    try (var context = SpringApplication.run(ExampleApplication.class, args)) {
      Catalog catalog = context.getBean(Catalog.class);
      System.out.println(catalog.find(101));
      System.out.println(catalog.find(101));
      catalog.update(101, "Updated");
      System.out.println(catalog.find(101));
      catalog.remove(101);
      System.out.println(catalog.find(101));
    }
  }
}
