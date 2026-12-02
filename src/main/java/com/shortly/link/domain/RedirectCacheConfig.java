package com.shortly.link.domain;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Redirect cache wiring (docs/architecture.md §6b.1): a {@link CachedLinkQueryService}
 * decorator is created as the primary {@link LinkQueryPort} when
 * {@code shortly.cache.redirect.enabled=true} (the default). With the cache disabled,
 * {@link LinkQueryService} remains the only {@link LinkQueryPort} bean and the baseline
 * behavior is restored (FR-P3: cache can be disabled for comparison runs).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RedirectCacheProperties.class)
@ConditionalOnProperty(prefix = "shortly.cache.redirect", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RedirectCacheConfig {

    private static final String METRIC_PREFIX = "cache.redirect";

    @Bean
    @Primary
    LinkQueryPort cachedLinkQueryService(LinkQueryService delegate,
            RedirectCacheProperties properties,
            MeterRegistry meterRegistry) {
        Caffeine<Object, Object> builder = Caffeine.newBuilder()
                .expireAfterWrite(properties.ttl() != null ? properties.ttl() : Duration.ofMinutes(5))
                .maximumSize(properties.maxSize() != null ? properties.maxSize() : 10_000L)
                .recordStats();
        Cache<Long, LinkView> cache = builder.build();

        CaffeineCacheMetrics.monitor(meterRegistry, cache, "redirect", new String[0]);

        return new CachedLinkQueryService(cache, delegate);
    }
}
