package com.shortly;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Redirect cache correctness end-to-end (docs/requirements.md FR-P3,
 * docs/architecture.md §6b.3, development plan §3 "Cache integration"):
 * warm cache → delete → 404 (eviction on delete), and a cached link whose
 * expiresAt passes resolves to 410 (per-request expiry check on cache hits).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class RedirectCacheIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("warm cache → soft delete → redirect 404 (eviction on delete)")
    void deleteEvictsCache() throws Exception {
        CreatedLink link = createLink("https://example.com/cache-delete", null);

        // warm the cache
        mockMvc.perform(get("/{code}", link.code())).andExpect(status().isFound());

        // delete → eviction (after commit) → 404 despite the warm cache
        mockMvc.perform(delete("/api/v1/links/{code}", link.code()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/{code}", link.code())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("cached link whose expiresAt passes resolves to 410 (expiry checked per request)")
    void cachedLinkThatExpiresReturns410() throws Exception {
        // expires 2s in the future: far inside the 5m entry TTL, so the entry is
        // still cached when expiry happens — the hit must re-check expiresAt
        Instant expiresAt = Instant.now().plus(2, ChronoUnit.SECONDS);
        CreatedLink link = createLink("https://example.com/cache-expiry", expiresAt);

        // warm the cache while the link is active
        mockMvc.perform(get("/{code}", link.code())).andExpect(status().isFound());

        // deterministic wait: sleep past expiry (2s) with margin; the 5m entry TTL
        // is far away, so the entry is still cached when this GET arrives
        Thread.sleep(Duration.between(Instant.now(), expiresAt).plusMillis(1500).toMillis());

        // cache hit: the cached expiresAt is compared to the current Clock → 410
        mockMvc.perform(get("/{code}", link.code())).andExpect(status().isGone());
    }

    private record CreatedLink(String code, Long id) {
    }

    private CreatedLink createLink(String url, Instant expiresAt) throws Exception {
        String request = "{\"url\": \"" + url + "\""
                + (expiresAt != null ? ", \"expiresAt\": \"" + expiresAt + "\"" : "")
                + "}";
        MvcResult result = mockMvc.perform(post("/api/v1/links")
                        .contentType("application/json")
                        .content(request))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return new CreatedLink(node.get("shortCode").asString(), node.get("id").asLong());
    }
}
