package com.shortly.link.api;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;

/**
 * Create-request DTO with Bean Validation for the request shape (docs/requirements.md
 * §4 layering: shape here, semantics in the service).
 */
public record CreateLinkRequest(

        @NotBlank
        String url,

        Instant expiresAt) {
}
