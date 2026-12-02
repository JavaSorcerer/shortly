package com.shortly.link.domain;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.shortly.link.persistence.Link;
import com.shortly.link.persistence.LinkRepository;
import com.shortly.shared.base62.Base62Codec;

/**
 * Link management business logic (docs/architecture.md §8). Owns the semantic URL
 * validation rules and the expiresAt rules (docs/requirements.md §4); controllers
 * and repositories stay free of business logic.
 */
@Service
public class LinkService {

    private static final int MAX_URL_LENGTH = 2048;

    private final LinkRepository linkRepository;
    private final Clock clock;
    private final ObjectProvider<CachedLinkQueryService> redirectCache;

    public LinkService(LinkRepository linkRepository, Clock clock,
            ObjectProvider<CachedLinkQueryService> redirectCache) {
        this.linkRepository = linkRepository;
        this.clock = clock;
        this.redirectCache = redirectCache;
    }

    @Transactional
    public LinkInfo create(String rawUrl, Instant expiresAt) {
        String url = validateUrl(rawUrl);
        validateExpiresAt(expiresAt);
        Link link = new Link(url, expiresAt, Instant.now(clock));
        Link saved = linkRepository.save(link);
        return toInfo(saved);
    }

    @Transactional(readOnly = true)
    public LinkInfo getByCode(String code) {
        Link link = findActiveLink(code);
        return toInfo(link);
    }

    /**
     * Soft delete: stamps {@code deleted_at}; the row stays in the table
     * (docs/requirements.md FR-04). Unknown or already-deleted link → 404.
     * The redirect cache entry is evicted after the delete commits, so a deleted
     * link resolves to 404 immediately (docs/architecture.md §6b.3).
     */
    @Transactional
    public void deleteByCode(String code) {
        Link link = findActiveLink(code);
        link.markDeleted(Instant.now(clock));
        linkRepository.save(link);
        evictAfterCommit(link.getId());
    }

    /**
     * Cache eviction must not fire on rollback, and firing before commit would let a
     * concurrent read re-cache the still-active row between eviction and commit;
     * therefore it is deferred to after-commit. No-op when the cache is disabled
     * (no decorator bean exists).
     */
    private void evictAfterCommit(Long id) {
        Runnable evict = () -> redirectCache.ifAvailable(cache -> cache.evict(id));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    evict.run();
                }
            });
        } else {
            evict.run();
        }
    }

    private Link findActiveLink(String code) {
        long id;
        try {
            id = Base62Codec.decode(code);
        } catch (IllegalArgumentException e) {
            throw new LinkNotFoundException(code);
        }
        return linkRepository.findById(id)
                .orElseThrow(() -> new LinkNotFoundException(code));
    }

    private String validateUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new InvalidUrlException("URL must not be blank");
        }
        String url = rawUrl.trim();
        if (url.length() > MAX_URL_LENGTH) {
            throw new InvalidUrlException("URL must not exceed " + MAX_URL_LENGTH + " characters");
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new InvalidUrlException("URL is not a valid URI: " + rawUrl);
        }
        if (!uri.isAbsolute()) {
            throw new InvalidUrlException("URL must be absolute");
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new InvalidUrlException("URL scheme must be http or https");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new InvalidUrlException("URL host must be present");
        }
        if (!isAscii(url)) {
            throw new InvalidUrlException("URL must contain ASCII characters only");
        }
        if (uri.getRawUserInfo() != null) {
            throw new InvalidUrlException("URL must not contain userinfo");
        }
        return url;
    }

    private boolean isAscii(String value) {
        return value.chars().allMatch(c -> c < 128);
    }

    private void validateExpiresAt(Instant expiresAt) {
        if (expiresAt == null) {
            return;
        }
        Instant now = Instant.now(clock);
        if (!expiresAt.isAfter(now)) {
            throw new InvalidUrlException("expiresAt must be in the future");
        }
        // Calendar arithmetic (1 calendar year, not 365 days) — Instant does not
        // support ChronoUnit.YEARS, so convert via ZonedDateTime (requirements §4).
        Instant maxAllowed = now.atZone(ZoneOffset.UTC).plusYears(1).toInstant();
        if (expiresAt.isAfter(maxAllowed)) {
            throw new InvalidUrlException("expiresAt must not be later than 1 year after creation");
        }
    }

    private LinkInfo toInfo(Link link) {
        LinkStatus status = isExpired(link) ? LinkStatus.EXPIRED : LinkStatus.ACTIVE;
        return new LinkInfo(link.getId(), link.getUrl(), link.getCreatedAt(), link.getExpiresAt(), status);
    }

    private boolean isExpired(Link link) {
        Instant expiresAt = link.getExpiresAt();
        return expiresAt != null && !expiresAt.isAfter(Instant.now(clock));
    }
}
