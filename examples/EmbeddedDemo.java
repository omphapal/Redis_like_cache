import omcache.OmCache;
import java.time.Duration;
import java.util.Set;

public class EmbeddedDemo {
    public static void main(String[] args) {
        try (var cache = OmCache.builder().maxMemoryMB(16)
                .loaderTimeout(Duration.ofSeconds(2)).build()) {
            cache.set("name", "Omkar");
            System.out.println(cache.get("name"));
            String user = cache.getOrLoad("user:101", Duration.ofMinutes(5), () -> "Omkar Phapal");
            System.out.println(user);
            cache.put("product:101", "Camera", Set.of("electronics"));
            System.out.println("Removed " + cache.invalidateTag("electronics"));
        }
    }
}
