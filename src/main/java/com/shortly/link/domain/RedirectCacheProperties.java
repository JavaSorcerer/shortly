package com.shortly.link.domain;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Redirect cache settings (docs/architecture.md §6b.2): master switch, entry TTL
 * and maximum size. application.properties carries the defaults
 * (enabled=true, ttl=5m, maxSize=10000); {@link RedirectCacheConfig} applies the
 * same fallbacks for any unset value.
 */
@ConfigurationProperties(prefix = "shortly.cache.redirect")
public record RedirectCacheProperties(
        Boolean enabled,
        Duration ttl,
        Long maxSize) {
}
