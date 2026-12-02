package com.shortly.link.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the redirect cache decorator (docs/architecture.md §6b.3):
 * hit/miss behavior, no negative caching, eviction, and pass-through safety.
 */
class CachedLinkQueryServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final LinkView LINK_ONE = new LinkView(1L, "https://example.com/one", NOW, null);

    private Cache<Long, LinkView> cache;
    private LinkQueryPort delegate;
    private CachedLinkQueryService service;

    @BeforeEach
    void setUp() {
        cache = Caffeine.newBuilder().build();
        delegate = mock(LinkQueryPort.class);
        when(delegate.findActiveById(1L)).thenReturn(Optional.of(LINK_ONE));
        when(delegate.findActiveById(99L)).thenReturn(Optional.empty());
        service = new CachedLinkQueryService(cache, delegate);
    }

    @Test
    @DisplayName("first lookup is a miss (delegates), second is a hit (no delegate call)")
    void missThenHit() {
        assertThat(service.findActiveById(1L)).contains(LINK_ONE);
        assertThat(service.findActiveById(1L)).contains(LINK_ONE);
        verify(delegate, times(1)).findActiveById(1L);
    }

    @Test
    @DisplayName("empty results are never cached (no negative caching)")
    void emptyResultsAreNeverCached() {
        assertThat(service.findActiveById(99L)).isEmpty();
        assertThat(service.findActiveById(99L)).isEmpty();
        verify(delegate, times(2)).findActiveById(99L);
        assertThat(cache.estimatedSize()).isZero();
    }

    @Test
    @DisplayName("evict removes the entry so the next lookup re-reads the delegate")
    void evictForcesReload() {
        service.findActiveById(1L);
        service.evict(1L);
        service.findActiveById(1L);
        verify(delegate, times(2)).findActiveById(1L);
    }

    @Test
    @DisplayName("evicting an absent id is a harmless no-op")
    void evictAbsentIdIsNoOp() {
        service.evict(123456L);
        assertThat(cache.estimatedSize()).isZero();
    }

    @Test
    @DisplayName("cached LinkView is immutable and shared by value")
    void cachedValueIsTheView() {
        service.findActiveById(1L);
        LinkView cached = cache.getIfPresent(1L);
        assertThat(cached).isSameAs(LINK_ONE);
        assertThat(cached.url()).isEqualTo("https://example.com/one");
    }
}
