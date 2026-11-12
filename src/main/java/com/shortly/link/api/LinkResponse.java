package com.shortly.link.api;

import java.time.Instant;

import com.shortly.link.domain.LinkInfo;
import com.shortly.link.domain.LinkStatus;

/**
 * Link response DTO (docs/requirements.md §3.1).
 */
public record LinkResponse(
        Long id,
        String shortCode,
        String shortUrl,
        String url,
        Instant createdAt,
        Instant expiresAt,
        LinkStatus status) {

    public static LinkResponse from(LinkInfo info, String shortCode, String shortUrl) {
        return new LinkResponse(info.id(), info.url(), shortUrl, info.url(),
                info.createdAt(), info.expiresAt(), info.status());
    }
}
