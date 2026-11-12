package com.shortly.link.api;

import java.net.URI;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.shortly.link.domain.LinkInfo;
import com.shortly.link.domain.LinkService;
import com.shortly.shared.base62.Base62Codec;

/**
 * Link management REST API (docs/requirements.md §3):
 * POST /api/v1/links, GET|DELETE /api/v1/links/{code}. No business logic here.
 */
@RestController
@RequestMapping("/api/v1/links")
public class LinkController {

    private final LinkService linkService;
    private final String baseUrl;

    public LinkController(LinkService linkService,
                          @org.springframework.beans.factory.annotation.Value("${shortly.base-url}") String baseUrl) {
        this.linkService = linkService;
        this.baseUrl = baseUrl;
    }

    @PostMapping
    public ResponseEntity<LinkResponse> create(@Valid @RequestBody CreateLinkRequest request) {
        LinkInfo info = linkService.create(request.url(), request.expiresAt());
        String shortCode = Base62Codec.encode(info.id());
        String shortUrl = buildShortUrl(shortCode);
        LinkResponse response = LinkResponse.from(info, shortCode, shortUrl);
        URI location = URI.create(baseUrl + "/api/v1/links/" + shortCode);
        return ResponseEntity.status(HttpStatus.CREATED).location(location).body(response);
    }

    @GetMapping("/{code}")
    public LinkResponse getByCode(@PathVariable String code) {
        LinkInfo info = linkService.getByCode(code);
        String shortCode = Base62Codec.encode(info.id());
        return LinkResponse.from(info, shortCode, buildShortUrl(shortCode));
    }

    @DeleteMapping("/{code}")
    public ResponseEntity<Void> deleteByCode(@PathVariable String code) {
        linkService.deleteByCode(code);
        return ResponseEntity.noContent().build();
    }

    private String buildShortUrl(String shortCode) {
        return baseUrl + "/" + shortCode;
    }
}
