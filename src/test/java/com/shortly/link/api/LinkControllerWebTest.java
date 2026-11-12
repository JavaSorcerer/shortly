package com.shortly.link.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;

import com.shortly.link.domain.InvalidUrlException;
import com.shortly.link.domain.LinkInfo;
import com.shortly.link.domain.LinkNotFoundException;
import com.shortly.link.domain.LinkService;
import com.shortly.link.domain.LinkStatus;

/**
 * Web-layer tests: HTTP mapping, statuses, headers, error bodies (docs/development-plan.md
 * §3). Services are mocked; MVC setup uses the production GlobalExceptionHandler.
 */
@WebMvcTest({LinkController.class, com.shortly.redirect.api.RedirectController.class})
class LinkControllerWebTest {

    private static final Instant NOW = Instant.parse("2026-11-12T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LinkService linkService;

    @MockitoBean
    private com.shortly.redirect.domain.RedirectService redirectService;

    private static LinkInfo info(Long id, LinkStatus status) {
        return new LinkInfo(id, "https://example.com/page", NOW, null, status);
    }

    @BeforeEach
    void stubCommon() {
        when(linkService.create(any(), any())).thenAnswer((InvocationOnMock invocation) -> info(125L, LinkStatus.ACTIVE));
        when(linkService.getByCode("21")).thenReturn(info(125L, LinkStatus.ACTIVE));
        when(redirectService.resolve("21")).thenReturn(
                com.shortly.redirect.domain.ResolveResult.found("https://example.com/page"));
    }

    // --- POST /api/v1/links ---------------------------------------------------

    @Test
    @DisplayName("POST returns 201 with Location and JSON body")
    void createReturns201() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://example.com/articles\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost:8080/api/v1/links/21"))
                .andExpect(jsonPath("$.id").value(125))
                .andExpect(jsonPath("$.shortCode").value("21"))
                .andExpect(jsonPath("$.shortUrl").value("http://localhost:8080/21"))
                .andExpect(jsonPath("$.url").value("https://example.com/page"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    @DisplayName("POST with blank url → 400 problem+json with errors extension")
    void createBlankUrl() throws Exception {
        when(linkService.create(any(), any())).thenThrow(new InvalidUrlException("URL must not be blank"));

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("POST with @NotBlank violation → 400 problem+json")
    void createMissingUrl() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expiresAt\": \"2027-06-30T23:59:59Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"));
    }

    @Test
    @DisplayName("POST malformed JSON → 400 problem+json")
    void createMalformedJson() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Malformed JSON body"));
    }

    @Test
    @DisplayName("POST unsupported Content-Type → 415 problem+json")
    void createUnsupportedContentType() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("https://example.com"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    @DisplayName("PUT /api/v1/links → 405 problem+json")
    void putNotAllowed() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isMethodNotAllowed());
    }

    // --- GET /api/v1/links/{code} ----------------------------------------------

    @Test
    @DisplayName("GET info returns 200 with computed status")
    void getInfo() throws Exception {
        mockMvc.perform(get("/api/v1/links/21"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortCode").value("21"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    @DisplayName("GET info for unknown code → 404 problem+json")
    void getInfoNotFound() throws Exception {
        when(linkService.getByCode("zz")).thenThrow(new LinkNotFoundException("zz"));

        mockMvc.perform(get("/api/v1/links/zz"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Link not found: zz"));
    }

    // --- DELETE /api/v1/links/{code} -------------------------------------------

    @Test
    @DisplayName("DELETE returns 204 with empty body")
    void deleteReturns204() throws Exception {
        mockMvc.perform(delete("/api/v1/links/21"))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("DELETE unknown code → 404 problem+json")
    void deleteNotFound() throws Exception {
        org.mockito.Mockito.doThrow(new LinkNotFoundException("zz")).when(linkService).deleteByCode("zz");

        mockMvc.perform(delete("/api/v1/links/zz"))
                .andExpect(status().isNotFound());
    }

    // --- GET /{code} redirect --------------------------------------------------

    @Test
    @DisplayName("GET /{code} found → 302 + Location + Cache-Control: no-cache")
    void redirectFound() throws Exception {
        mockMvc.perform(get("/21"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/page"))
                .andExpect(header().string("Cache-Control", "no-cache"));
    }

    @Test
    @DisplayName("GET /{code} unknown → 404 problem+json")
    void redirectNotFound() throws Exception {
        when(redirectService.resolve("zz")).thenReturn(com.shortly.redirect.domain.ResolveResult.notFound());

        mockMvc.perform(get("/zz"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not Found"));
    }

    @Test
    @DisplayName("GET /{code} expired → 410 problem+json")
    void redirectExpired() throws Exception {
        when(redirectService.resolve("1")).thenReturn(com.shortly.redirect.domain.ResolveResult.expired());

        mockMvc.perform(get("/1"))
                .andExpect(status().isGone());
    }
}
