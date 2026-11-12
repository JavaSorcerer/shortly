package com.shortly.redirect.api;

import java.net.URI;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.shortly.link.domain.LinkExpiredException;
import com.shortly.link.domain.LinkNotFoundException;
import com.shortly.redirect.domain.ResolveResult;
import com.shortly.redirect.domain.ResolveResultType;
import com.shortly.redirect.domain.RedirectService;

/**
 * Redirect endpoint (docs/requirements.md FR-02): GET /{code} →
 * 302 + Location + Cache-Control: no-cache | 404 | 410 (problem+json via
 * GlobalExceptionHandler). No business logic here.
 */
@RestController
public class RedirectController {

    private final RedirectService redirectService;

    public RedirectController(RedirectService redirectService) {
        this.redirectService = redirectService;
    }

    @GetMapping("/{code}")
    public ResponseEntity<Void> redirect(@PathVariable String code) {
        ResolveResult result = redirectService.resolve(code);
        return switch (result.type()) {
            case FOUND -> ResponseEntity.status(HttpStatus.FOUND)
                    .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                    .location(URI.create(result.targetUrl()))
                    .build();
            case EXPIRED -> throw new LinkExpiredException(code);
            case NOT_FOUND -> throw new LinkNotFoundException(code);
        };
    }
}
