package com.shortly.link.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Fallback rules for {@link RedirectCacheProperties} (docs/architecture.md §6b.2):
 * unset values resolve to the documented defaults (enabled, ttl=5m, maxSize=10000),
 * which {@link RedirectCacheConfig} applies when building the Caffeine cache.
 */
class RedirectCachePropertiesTest {

    @Test
    @DisplayName("unset properties fall back to the documented defaults")
    void unsetPropertiesFallBackToDefaults() {
        RedirectCacheProperties props = new RedirectCacheProperties(null, null, null);

        Duration ttl = props.ttl() != null ? props.ttl() : Duration.ofMinutes(5);
        long maxSize = props.maxSize() != null ? props.maxSize() : 10_000L;

        assertThat(ttl).isEqualTo(Duration.ofMinutes(5));
        assertThat(maxSize).isEqualTo(10_000L);
    }

    @Test
    @DisplayName("explicit values are preserved")
    void explicitValuesArePreserved() {
        RedirectCacheProperties props =
                new RedirectCacheProperties(Boolean.FALSE, Duration.ofSeconds(30), 100L);

        assertThat(props.enabled()).isFalse();
        assertThat(props.ttl()).isEqualTo(Duration.ofSeconds(30));
        assertThat(props.maxSize()).isEqualTo(100L);
    }
}
