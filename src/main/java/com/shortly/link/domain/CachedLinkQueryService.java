package com.shortly.link.domain;

import java.util.Optional;

import com.github.benmanes.caffeine.cache.Cache;

/**
 * {@link LinkQueryPort} decorator with a Caffeine cache (docs/architecture.md §6b):
 * positive lookups are cached {@code id → LinkView}; empty results are never stored
 * (no negative caching — a lost eviction must degrade to a cache miss, never to a
 * stale redirect). Expiry is deliberately NOT handled here: it is re-checked per
 * request in {@code RedirectService} against the {@code Clock}, so an expired link
 * resolves to 410 even on a cache hit.
 */
public class CachedLinkQueryService implements LinkQueryPort {

    private final Cache<Long, LinkView> cache;
    private final LinkQueryPort delegate;

    public CachedLinkQueryService(Cache<Long, LinkView> cache, LinkQueryPort delegate) {
        this.cache = cache;
        this.delegate = delegate;
    }

    @Override
    public Optional<LinkView> findActiveById(Long id) {
        LinkView cached = cache.getIfPresent(id);
        if (cached != null) {
            return Optional.of(cached);
        }
        Optional<LinkView> loaded = delegate.findActiveById(id);
        loaded.ifPresent(view -> cache.put(id, view));
        return loaded;
    }

    /**
     * Removes the entry for the given link id. Called by {@code LinkService} after a
     * soft delete commits, so a deleted link resolves to 404 immediately (single
     * instance).
     */
    public void evict(Long id) {
        cache.invalidate(id);
    }
}
