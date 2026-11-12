package com.shortly.redirect.domain;

import java.time.Clock;
import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.shortly.link.domain.LinkQueryPort;
import com.shortly.link.domain.LinkView;
import com.shortly.shared.base62.Base62Codec;

/**
 * Redirect business logic (docs/architecture.md §9): decode the code (malformed or
 * non-canonical → NOT_FOUND), look up the active link via the link module's read
 * port, then check expiry. Read-only; no writes.
 */
@Service
public class RedirectService {

    private final LinkQueryPort linkQueryPort;
    private final Clock clock;

    public RedirectService(LinkQueryPort linkQueryPort, Clock clock) {
        this.linkQueryPort = linkQueryPort;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ResolveResult resolve(String code) {
        long id;
        try {
            id = Base62Codec.decode(code);
        } catch (IllegalArgumentException e) {
            return ResolveResult.notFound();
        }
        return linkQueryPort.findActiveById(id)
                .map(view -> {
                    Instant expiresAt = view.expiresAt();
                    if (expiresAt != null && !expiresAt.isAfter(Instant.now(clock))) {
                        return ResolveResult.expired();
                    }
                    return ResolveResult.found(view.url());
                })
                .orElse(ResolveResult.notFound());
    }
}
