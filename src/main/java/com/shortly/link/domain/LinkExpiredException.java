package com.shortly.link.domain;

/**
 * Thrown when a link exists but its {@code expiresAt} has passed.
 * Maps to 410 on redirect (docs/requirements.md FR-02).
 */
public class LinkExpiredException extends RuntimeException {

    private final String code;

    public LinkExpiredException(String code) {
        super("Link expired: " + code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
