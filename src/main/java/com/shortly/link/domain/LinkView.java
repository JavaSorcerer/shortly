package com.shortly.link.domain;

import java.time.Instant;

/**
 * Read-only view of an active link exposed to other modules (e.g. redirect).
 * Keeps the JPA entity inside the link module (docs/architecture.md §1:
 * redirect depends on the link module's domain port, not on its persistence).
 */
public record LinkView(Long id, String url, Instant createdAt, Instant expiresAt) {
}
