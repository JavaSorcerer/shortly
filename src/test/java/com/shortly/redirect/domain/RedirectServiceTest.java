package com.shortly.redirect.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.shortly.link.domain.LinkQueryPort;
import com.shortly.link.domain.LinkView;
import com.shortly.shared.base62.Base62Codec;

class RedirectServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:00:00Z");

    private LinkQueryPort linkQueryPort;
    private Clock clock;
    private RedirectService redirectService;

    @BeforeEach
    void setUp() {
        linkQueryPort = mock(LinkQueryPort.class);
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(NOW);
        redirectService = new RedirectService(linkQueryPort, clock);
    }

    @Test
    @DisplayName("resolve: active link → FOUND with target URL")
    void resolvesActiveLink() {
        when(linkQueryPort.findActiveById(125L)).thenReturn(
                Optional.of(new LinkView(125L, "https://example.com/articles", NOW, null)));

        ResolveResult result = redirectService.resolve("21");

        assertThat(result.type()).isEqualTo(ResolveResultType.FOUND);
        assertThat(result.targetUrl()).isEqualTo("https://example.com/articles");
    }

    @Test
    @DisplayName("resolve: unknown id → NOT_FOUND")
    void unknownId() {
        when(linkQueryPort.findActiveById(999L)).thenReturn(Optional.empty());

        assertThat(redirectService.resolve(Base62Codec.encode(999L)).type())
                .isEqualTo(ResolveResultType.NOT_FOUND);
    }

    @Test
    @DisplayName("resolve: malformed code → NOT_FOUND (not 400)")
    void malformedCode() {
        assertThat(redirectService.resolve("http://evil").type())
                .isEqualTo(ResolveResultType.NOT_FOUND);
        assertThat(redirectService.resolve("021").type())
                .isEqualTo(ResolveResultType.NOT_FOUND);
    }

    @Test
    @DisplayName("resolve: expired link → EXPIRED")
    void expiredLink() {
        when(linkQueryPort.findActiveById(5L)).thenReturn(
                Optional.of(new LinkView(5L, "https://example.com", NOW.minusSeconds(120), NOW.minusSeconds(60))));

        ResolveResult result = redirectService.resolve(Base62Codec.encode(5L));

        assertThat(result.type()).isEqualTo(ResolveResultType.EXPIRED);
        assertThat(result.targetUrl()).isNull();
    }

    @Test
    @DisplayName("resolve: expiresAt exactly now → EXPIRED (strictly-future rule)")
    void expiresAtExactlyNow() {
        when(linkQueryPort.findActiveById(5L)).thenReturn(
                Optional.of(new LinkView(5L, "https://example.com", NOW.minusSeconds(120), NOW)));

        assertThat(redirectService.resolve(Base62Codec.encode(5L)).type())
                .isEqualTo(ResolveResultType.EXPIRED);
    }

    @Test
    @DisplayName("resolve: link expiring in the future → FOUND")
    void notYetExpired() {
        when(linkQueryPort.findActiveById(5L)).thenReturn(
                Optional.of(new LinkView(5L, "https://example.com", NOW.minusSeconds(120), NOW.plusSeconds(60))));

        assertThat(redirectService.resolve(Base62Codec.encode(5L)).type())
                .isEqualTo(ResolveResultType.FOUND);
    }
}
