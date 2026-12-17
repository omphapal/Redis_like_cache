package omcache.spring;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("omcache")
public record OmCacheProperties(
    @DefaultValue("EMBEDDED") Mode mode,
    @DefaultValue("5m") Duration ttl,
    @DefaultValue("64") int maxMemoryMb,
    @DefaultValue("6380") int port,
    @DefaultValue("4") int poolSize,
    @DefaultValue("3s") Duration timeout,
    @DefaultValue("spring") String prefix) {
  public enum Mode {
    EMBEDDED,
    REMOTE
  }

  public OmCacheProperties {
    if (ttl.toMillis() < 1
        || timeout.toMillis() < 1
        || timeout.toMillis() > Integer.MAX_VALUE
        || maxMemoryMb < 1
        || port < 1
        || port > 65535
        || poolSize < 1
        || poolSize > 128
        || !prefix.matches("[A-Za-z0-9_.-]{1,100}"))
      throw new IllegalArgumentException("Invalid OmCache configuration");
  }
}
