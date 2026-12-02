package com.shortly.link.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * TTL behavior of the redirect cache, using a fake ticker (development plan P5:
 * "TTL via injectable Ticker") so no test waits on real time.
 */
class CachedLinkQueryServiceTtlTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:00:00Z");
    private static final LinkView A_LINK = new LinkView(7L, "https://example.com/seven", NOW, null);

    private AtomicLong nanos;
    private LinkQueryPort delegate;
    private CachedLinkQueryService service;

    @BeforeEach
    void setUp() {
        nanos = new AtomicLong();
        delegate = mock(LinkQueryPort.class);
        when(delegate.findActiveById(7L)).thenReturn(Optional.of(A_LINK));
        Ticker ticker = nanos::get;
        Cache<Long, LinkView> cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofMinutes(5))
                .ticker(ticker)
                .build();
        service = new CachedLinkQueryService(cache, delegate);
    }

    @Test
    @DisplayName("entry within TTL stays cached (second lookup does not hit the delegate)")
    void entryWithinTtlIsServedFromCache() {
        service.findActiveById(7L);
        nanos.addAndGet(Duration.ofMinutes(4).toNanos());
        service.findActiveById(7L);
        verify(delegate, times(1)).findActiveById(7L);
    }

    @Test
    @DisplayName("entry older than TTL expires and the delegate is consulted again")
    void entryBeyondTtlExpires() {
        service.findActiveById(7L);
        nanos.addAndGet(Duration.ofMinutes(6).toNanos());
        service.findActiveById(7L);
        verify(delegate, times(2)).findActiveById(7L);
    }
}
