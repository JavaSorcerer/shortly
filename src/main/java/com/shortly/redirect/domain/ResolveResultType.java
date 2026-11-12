package com.shortly.redirect.domain;

/**
 * Result of resolving a short code (docs/architecture.md §8).
 */
public enum ResolveResultType {
    FOUND, NOT_FOUND, EXPIRED
}
