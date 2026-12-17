package omcache.spring;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.cache.CacheAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@AutoConfiguration(before = CacheAutoConfiguration.class)
@EnableConfigurationProperties(OmCacheProperties.class)
@ConditionalOnMissingBean(CacheManager.class)
@ConditionalOnProperty(
    prefix = "omcache",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true)
public class OmCacheAutoConfiguration {
  @Bean(destroyMethod = "close")
  public OmCacheManager omCacheManager(OmCacheProperties properties) {
    return new OmCacheManager(properties);
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnClass(name = "org.springframework.boot.actuate.health.HealthIndicator")
  static class HealthConfiguration {
    @Bean
    HealthIndicator omCacheHealthIndicator(OmCacheManager manager) {
      return () -> {
        try {
          return (manager.ping() ? Health.up() : Health.down())
              .withDetails(manager.statistics())
              .build();
        } catch (RuntimeException failure) {
          return Health.down().build();
        }
      };
    }
  }
}
