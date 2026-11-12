package com.shortly.link.domain;

/**
 * Thrown when a create request violates the semantic validation rules of
 * docs/requirements.md §4 — the URL rules or the {@code expiresAt} rules.
 * Maps to 400.
 */
public class InvalidUrlException extends RuntimeException {

    public InvalidUrlException(String message) {
        super(message);
    }
}
