package com.shortly.redirect.domain;

/**
 * Resolution of a short code: FOUND carries the target URL (docs/architecture.md §9).
 */
public record ResolveResult(ResolveResultType type, String targetUrl) {

    public static ResolveResult found(String targetUrl) {
        return new ResolveResult(ResolveResultType.FOUND, targetUrl);
    }

    public static ResolveResult notFound() {
        return new ResolveResult(ResolveResultType.NOT_FOUND, null);
    }

    public static ResolveResult expired() {
        return new ResolveResult(ResolveResultType.EXPIRED, null);
    }
}
