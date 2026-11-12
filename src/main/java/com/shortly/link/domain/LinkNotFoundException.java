package com.shortly.link.domain;

/**
 * Thrown when a short code does not resolve to an active (non-deleted) link:
 * malformed Base62, unknown ID, or a soft-deleted link. Maps to 404.
 */
public class LinkNotFoundException extends RuntimeException {

    private final String code;

    public LinkNotFoundException(String code) {
        super("Link not found: " + code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
