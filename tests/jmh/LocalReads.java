package benchmarks;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import omcache.OmCache;
import org.openjdk.jmh.annotations.*;

/** Single-reader embedded public API comparisons. No network or eviction pressure. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations=3, time=1)
@Measurement(iterations=5, time=1)
@Fork(value=2, jvmArgsAppend={"-Xms256m","-Xmx256m"})
public class LocalReads {
    @Param({"10000","100000"}) public int size;
    private final ConcurrentHashMap<String,String> map = new ConcurrentHashMap<>();
    private final Cache<String,String> caffeine = Caffeine.newBuilder().build();
    private OmCache embedded;
    private String[] keys;
    private int index;

    @Setup public void setup() {
        embedded = OmCache.builder().maxMemoryMB(64).build();
        keys = new String[size];
        for (int i=0; i<size; i++) {
            String key = "k:" + i;
            String value = Integer.toString(i) + "abcdefghijk";
            map.put(key,value);
            caffeine.put(key,value);
            embedded.set(key,value);
            keys[i] = new String(key);
        }
        for (String key : keys) {
            if (!map.get(key).equals(embedded.get(key)) || !map.get(key).equals(caffeine.getIfPresent(key)))
                throw new AssertionError("Setup failed");
        }
    }

    private String next() {
        if (index == size) index = 0;
        return keys[index++];
    }

    @Benchmark public String concurrentMapRead() { return map.get(next()); }
    @Benchmark public String caffeineRead() { return caffeine.getIfPresent(next()); }
    @Benchmark public String omCacheRead() { return embedded.get(next()); }

    @TearDown public void close() { embedded.close(); }
}
