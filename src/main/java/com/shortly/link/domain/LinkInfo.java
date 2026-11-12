package com.shortly.link.domain;

import java.time.Instant;

/**
 * Read model of a link served to the API layer (docs/architecture.md §8).
 * The JPA entity never leaves the persistence package.
 */
public record LinkInfo(Long id, String url, Instant createdAt, Instant expiresAt, LinkStatus status) {
}
