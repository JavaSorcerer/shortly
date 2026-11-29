package com.shortly;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end REST scenarios against a real PostgreSQL (Testcontainers),
 * covering Flyway migrations, soft-delete visibility, and status mapping
 * (docs/development-plan.md §3 integration level).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LinkLifecycleIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanTable() {
        // Tests must be idempotent: the Testcontainers PostgreSQL container may be
        // reused between Maven runs, so leftover rows would break assumptions.
        // Raw SQL bypasses @SQLRestriction and removes soft-deleted rows too.
        jdbcTemplate.update("DELETE FROM short_link");
    }

    private static String createBody(String url) {
        return "{\"url\": \"" + url + "\"}";
    }

    private String createLink(String url) throws Exception {
        String body = mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(url)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.shortCode").isNotEmpty())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        int start = body.indexOf("\"shortCode\":\"") + "\"shortCode\":\"".length();
        int end = body.indexOf('"', start);
        return body.substring(start, end);
    }

    @Test
    @DisplayName("Full cycle: create → 302 redirect → info → soft delete → all reads 404")
    void fullLifecycle() throws Exception {
        String code = createLink("https://example.com/articles/java-21");

        // redirect: 302 + Location + Cache-Control
        mockMvc.perform(get("/{code}", code))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/articles/java-21"))
                .andExpect(header().string("Cache-Control", "no-cache"));

        // info: 200 ACTIVE
        mockMvc.perform(get("/api/v1/links/{code}", code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shortCode").value(code))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        // delete: 204
        mockMvc.perform(delete("/api/v1/links/{code}", code))
                .andExpect(status().isNoContent());

        // after delete: redirect, info, and repeat delete all 404 with problem+json
        mockMvc.perform(get("/{code}", code))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not Found"));
        mockMvc.perform(get("/api/v1/links/{code}", code))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/links/{code}", code))
                .andExpect(status().isNotFound());

        // soft delete proof: the row is still in the table with deleted_at set
        Integer deletedCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM short_link WHERE url = ? AND deleted_at IS NOT NULL",
                Integer.class, "https://example.com/articles/java-21");
        org.assertj.core.api.Assertions.assertThat(deletedCount).isEqualTo(1);
    }

    @Test
    @DisplayName("Duplicate URLs produce independent links")
    void duplicateUrlsAllowed() throws Exception {
        String code1 = createLink("https://example.com/dup");
        String code2 = createLink("https://example.com/dup");

        org.assertj.core.api.Assertions.assertThat(code1).isNotEqualTo(code2);

        // deleting one does not affect the other
        mockMvc.perform(delete("/api/v1/links/{code}", code1))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/{code}", code2))
                .andExpect(status().isFound());
        mockMvc.perform(get("/{code}", code1))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Link without expiresAt never expires; expired link → 410 on redirect")
    void expirationHandling() throws Exception {
        // no expiresAt → active indefinitely
        String perpetual = createLink("https://example.com/perpetual");
        mockMvc.perform(get("/{code}", perpetual))
                .andExpect(status().isFound());

        // insert an already-expired link directly (created_at < expires_at < now, CHECK satisfied)
        jdbcTemplate.update(
                "INSERT INTO short_link (url, created_at, expires_at) VALUES (?, now() - interval '2 days', now() - interval '1 day')",
                "https://example.com/expired");
        Long expiredId = jdbcTemplate.queryForObject(
                "SELECT id FROM short_link WHERE url = ?", Long.class, "https://example.com/expired");
        String expiredCode = com.shortly.shared.base62.Base62Codec.encode(expiredId);

        mockMvc.perform(get("/{code}", expiredCode))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.title").value("Gone"));
        // info still shows the row with EXPIRED status
        mockMvc.perform(get("/api/v1/links/{code}", expiredCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    @Test
    @DisplayName("Invalid create requests → 400 with RFC 7807")
    void validationErrors() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("ftp://example.com/file")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Bad Request"));

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody("https://user:pass@example.com")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expiresAt\": \"2027-06-30T23:59:59Z\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://пример.испытание\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Unknown and malformed codes → 404; framework errors → problem+json")
    void notFoundAndFrameworkErrors() throws Exception {
        mockMvc.perform(get("/zzzzzzzz"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not Found"));

        mockMvc.perform(get("/{code}", "021"))
                .andExpect(status().isNotFound());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.title").value("Method Not Allowed"));

        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("https://example.com"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    @DisplayName("expiresAt more than 1 calendar year ahead → 400; CHECK constraint guards the DB")
    void oneYearRuleAndDbCheck() throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://example.com/far-future\", \"expiresAt\": \"2028-12-31T00:00:00Z\"}"))
                .andExpect(status().isBadRequest());

        // direct DB write violating the service rule but satisfying nothing → CHECK rejects
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                jdbcTemplate.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) conn -> {
                    try (var stmt = conn.prepareStatement(
                            "INSERT INTO short_link (url, created_at, expires_at) VALUES (?, now(), now() - interval '1 day')")) {
                        stmt.setString(1, "https://example.com/check-violation");
                        stmt.executeUpdate();
                    }
                    return null;
                })).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
