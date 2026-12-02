package com.shortly.link.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import com.shortly.link.persistence.Link;
import com.shortly.link.persistence.LinkRepository;

class LinkServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:00:00Z");

    private LinkRepository linkRepository;
    private Clock clock;
    private LinkService linkService;

    @BeforeEach
    void setUp() {
        linkRepository = mock(LinkRepository.class);
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(NOW);
        // cache absent: ObjectProvider resolves to nothing, same as disabled cache
        ObjectProvider<CachedLinkQueryService> noCache = new ObjectProvider<>() {
            @Override
            public CachedLinkQueryService getIfAvailable() {
                return null;
            }

            @Override
            public Stream<CachedLinkQueryService> stream() {
                return Stream.empty();
            }
        };
        linkService = new LinkService(linkRepository, clock, noCache);
    }

    @Test
    @DisplayName("create: valid URL without expiresAt returns ACTIVE link")
    void createValidUrl() {
        when(linkRepository.save(any(Link.class))).thenAnswer(invocation -> {
            Link link = invocation.getArgument(0);
            setLinkId(link, 125L);
            return link;
        });

        LinkInfo info = linkService.create("https://example.com/articles/java-21", null);

        assertThat(info.id()).isEqualTo(125L);
        assertThat(info.status()).isEqualTo(LinkStatus.ACTIVE);
        assertThat(info.url()).isEqualTo("https://example.com/articles/java-21");
        assertThat(info.createdAt()).isEqualTo(NOW);
        assertThat(info.expiresAt()).isNull();
    }

    @Test
    @DisplayName("create: trims surrounding whitespace of the URL")
    void createTrimsUrl() {
        when(linkRepository.save(any(Link.class))).thenAnswer(invocation -> {
            Link link = invocation.getArgument(0);
            setLinkId(link, 1L);
            return link;
        });

        LinkInfo info = linkService.create("  https://example.com  ", null);

        assertThat(info.url()).isEqualTo("https://example.com");
    }

    @Test
    @DisplayName("create: accepts expiresAt within one calendar year")
    void createAcceptsExpiresAtWithinOneYear() {
        Instant expiresAt = NOW.atZone(ZoneOffset.UTC).plusDays(1).toInstant();
        when(linkRepository.save(any(Link.class))).thenAnswer(invocation -> {
            Link link = invocation.getArgument(0);
            setLinkId(link, 1L);
            return link;
        });

        LinkInfo info = linkService.create("https://example.com", expiresAt);

        assertThat(info.expiresAt()).isEqualTo(expiresAt);
    }

    @Test
    @DisplayName("create: rejects expiresAt equal to now (400)")
    void createRejectsPastExpiresAt() {
        assertThatThrownBy(() -> linkService.create("https://example.com", NOW))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("future");
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: rejects expiresAt beyond one calendar year (400)")
    void createRejectsExpiresAtBeyondOneYear() {
        Instant expiresAt = NOW.atZone(ZoneOffset.UTC).plusYears(1).plusSeconds(1).toInstant();

        assertThatThrownBy(() -> linkService.create("https://example.com", expiresAt))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("1 year");
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: accepts expiresAt exactly one calendar year ahead (strict boundary)")
    void createBoundaryOneYear() {
        // exactly now.plusYears(1) is allowed (isAfter is strict)
        Instant expiresAt = NOW.atZone(ZoneOffset.UTC).plusYears(1).toInstant();
        when(linkRepository.save(any(Link.class))).thenAnswer(invocation -> {
            Link link = invocation.getArgument(0);
            setLinkId(link, 1L);
            return link;
        });

        LinkInfo info = linkService.create("https://example.com", expiresAt);

        assertThat(info.expiresAt()).isEqualTo(expiresAt);
    }

    // --- URL validation -------------------------------------------------------

    @Test
    @DisplayName("create: rejects blank URL (400)")
    void rejectsBlankUrl() {
        assertThatThrownBy(() -> linkService.create("   ", null))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("blank");
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: rejects non-http(s) schemes (400)")
    void rejectsNonHttpSchemes() {
        for (String url : new String[]{"ftp://example.com/file", "javascript:alert(1)", "file:///etc/passwd"}) {
            assertThatThrownBy(() -> linkService.create(url, null))
                    .isInstanceOf(InvalidUrlException.class)
                    .hasMessageContaining("scheme");
        }
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: rejects URL without host (400)")
    void rejectsMissingHost() {
        assertThatThrownBy(() -> linkService.create("http:///path", null))
                .isInstanceOf(InvalidUrlException.class);
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: rejects non-absolute URL (400)")
    void rejectsRelativeUrl() {
        assertThatThrownBy(() -> linkService.create("/relative/path", null))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("absolute");
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: rejects non-ASCII URL (400)")
    void rejectsNonAsciiUrl() {
        assertThatThrownBy(() -> linkService.create("https://пример.испытание/страница", null))
                .isInstanceOf(InvalidUrlException.class);
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: rejects URL longer than 2048 characters (400)")
    void rejectsTooLongUrl() {
        String url = "https://example.com/" + "a".repeat(2040);

        assertThatThrownBy(() -> linkService.create(url, null))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("2048");
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: accepts URL of exactly 2048 characters")
    void acceptsMaxLengthUrl() {
        // "https://example.com/" is 20 chars; +2028 'a' = exactly 2048
        String url = "https://example.com/" + "a".repeat(2028);
        when(linkRepository.save(any(Link.class))).thenAnswer(invocation -> {
            Link link = invocation.getArgument(0);
            setLinkId(link, 1L);
            return link;
        });

        LinkInfo info = linkService.create(url, null);
        assertThat(info.url()).hasSize(2048);
    }

    @Test
    @DisplayName("create: rejects URL with userinfo (400)")
    void rejectsUserinfoUrl() {
        assertThatThrownBy(() -> linkService.create("https://user:pass@example.com/page", null))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessageContaining("userinfo");
        verify(linkRepository, never()).save(any());
    }

    @Test
    @DisplayName("create: allows fragments and query parameters")
    void allowsFragmentsAndQuery() {
        when(linkRepository.save(any(Link.class))).thenAnswer(invocation -> {
            Link link = invocation.getArgument(0);
            setLinkId(link, 1L);
            return link;
        });

        LinkInfo info = linkService.create("https://example.com/page?q=1#section", null);
        assertThat(info.url()).isEqualTo("https://example.com/page?q=1#section");
    }

    // --- getByCode ------------------------------------------------------------

    @Test
    @DisplayName("getByCode: decodes code and returns link info")
    void getByCodeReturnsInfo() {
        Link link = new Link("https://example.com", null, NOW.minusSeconds(60));
        setLinkId(link, 125L);
        when(linkRepository.findById(125L)).thenReturn(Optional.of(link));

        LinkInfo info = linkService.getByCode("21");

        assertThat(info.id()).isEqualTo(125L);
        assertThat(info.status()).isEqualTo(LinkStatus.ACTIVE);
    }

    @Test
    @DisplayName("getByCode: unknown code throws LinkNotFoundException (404)")
    void getByCodeUnknownCode() {
        when(linkRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> linkService.getByCode(
                com.shortly.shared.base62.Base62Codec.encode(999L)))
                .isInstanceOf(LinkNotFoundException.class);
    }

    @Test
    @DisplayName("getByCode: malformed code throws LinkNotFoundException (404)")
    void getByCodeMalformedCode() {
        assertThatThrownBy(() -> linkService.getByCode("021"))
                .isInstanceOf(LinkNotFoundException.class);
    }

    @Test
    @DisplayName("getByCode: expired link reports EXPIRED status (still 200 on info)")
    void getByCodeExpiredLinkShowsExpiredStatus() {
        Link link = new Link("https://example.com", NOW.minusSeconds(10), NOW.minusSeconds(60));
        setLinkId(link, 7L);
        when(linkRepository.findById(7L)).thenReturn(Optional.of(link));

        LinkInfo info = linkService.getByCode(
                com.shortly.shared.base62.Base62Codec.encode(7L));

        assertThat(info.status()).isEqualTo(LinkStatus.EXPIRED);
    }

    // --- deleteByCode ---------------------------------------------------------

    @Test
    @DisplayName("deleteByCode: stamps deleted_at and saves (soft delete)")
    void deleteStampsDeletedAt() {
        Link link = new Link("https://example.com", null, NOW.minusSeconds(60));
        setLinkId(link, 125L);
        when(linkRepository.findById(125L)).thenReturn(Optional.of(link));

        linkService.deleteByCode("21");

        assertThat(link.getDeletedAt()).isEqualTo(NOW);
        verify(linkRepository).save(link);
    }

    @Test
    @DisplayName("deleteByCode: unknown code throws LinkNotFoundException (404)")
    void deleteUnknownCode() {
        when(linkRepository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> linkService.deleteByCode("1"))
                .isInstanceOf(LinkNotFoundException.class);
        verify(linkRepository, never()).save(any());
    }

    // --- helpers --------------------------------------------------------------

    /**
     * The entity ID is assigned by JPA at insert time; unit tests emulate that with
     * a reflection write into the private field to avoid exposing a setter.
     */
    private static void setLinkId(Link link, Long id) {
        try {
            var field = Link.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(link, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
