package com.shortly.shared.config;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.shortly.link.api.LinkController;
import com.shortly.link.domain.LinkInfo;
import com.shortly.link.domain.LinkService;
import com.shortly.link.domain.LinkStatus;
import com.shortly.redirect.api.RedirectController;
import com.shortly.redirect.domain.RedirectService;
import com.shortly.redirect.domain.ResolveResult;

/**
 * CORS contract for the separate frontend (docs/requirements.md §3.6): only
 * /api/** answers cross-origin requests, and only for configured origins.
 */
@WebMvcTest({LinkController.class, RedirectController.class})
@Import(CorsConfig.class)
class CorsConfigTest {

    private static final String ALLOWED_ORIGIN = "http://localhost:5173";
    private static final String FOREIGN_ORIGIN = "https://evil.example";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LinkService linkService;

    @MockitoBean
    private RedirectService redirectService;

    @BeforeEach
    void stubServices() {
        when(linkService.getByCode("21")).thenReturn(
                new LinkInfo(125L, "https://example.com/page", Instant.parse("2026-11-12T10:00:00Z"), null,
                        LinkStatus.ACTIVE));
        when(redirectService.resolve("21")).thenReturn(ResolveResult.found("https://example.com/page"));
    }

    @Test
    @DisplayName("preflight from an allowed origin is accepted for /api/**")
    void preflightAllowedOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/links")
                        .header("Origin", ALLOWED_ORIGIN)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ALLOWED_ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Methods", "GET,POST,DELETE"))
                .andExpect(header().string("Access-Control-Allow-Headers", "content-type"));
    }

    @Test
    @DisplayName("actual GET from an allowed origin carries Access-Control-Allow-Origin")
    void actualRequestAllowedOrigin() throws Exception {
        mockMvc.perform(get("/api/v1/links/21").header("Origin", ALLOWED_ORIGIN))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ALLOWED_ORIGIN));
    }

    @Test
    @DisplayName("preflight from an unconfigured origin is rejected without CORS headers")
    void preflightForeignOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/links")
                        .header("Origin", FOREIGN_ORIGIN)
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    @DisplayName("actuator endpoints are not exposed cross-origin")
    void actuatorNotCorsEnabled() throws Exception {
        mockMvc.perform(options("/actuator/health")
                        .header("Origin", ALLOWED_ORIGIN)
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    @DisplayName("redirect path is not cross-origin enabled")
    void redirectNotCorsEnabled() throws Exception {
        mockMvc.perform(get("/21").header("Origin", ALLOWED_ORIGIN))
                .andExpect(status().isFound())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
