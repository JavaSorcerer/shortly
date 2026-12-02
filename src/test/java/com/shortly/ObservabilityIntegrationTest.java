package com.shortly;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 1.0 observability (docs/requirements.md FR-P2, NFR-09): the Prometheus
 * endpoint is exposed with HTTP, JVM and HikariCP metric families, no sensitive
 * endpoint is reachable, and an HTTP request produces http.server.requests data.
 *
 * <p>{@code @AutoConfigureMetrics} is required because the actuator test starter
 * disables metrics export in tests by default (a context customizer sets
 * {@code management.defaults.metrics.export.enabled=false}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureMetrics
@Import(TestcontainersConfiguration.class)
class ObservabilityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /actuator/prometheus returns scrape text with HTTP, JVM and HikariCP metrics")
    void prometheusEndpointExposesExpectedMetricFamilies() throws Exception {
        // generate at least one instrumented HTTP request before scraping
        mockMvc.perform(post("/api/v1/links")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\": \"https://example.com/observability\"}"))
                .andExpect(status().isCreated());

        String body = mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).isNotBlank();
        // HTTP server metrics with histogram buckets (percentile-ready)
        assertThat(body).contains("http_server_requests_seconds_count");
        assertThat(body).contains("http_server_requests_seconds_bucket");
        // JVM memory and GC. jvm_gc_pause_seconds_* only appears after the first
        // GC, so assert the always-present memory-area GC families instead.
        assertThat(body).contains("jvm_memory_used_bytes");
        assertThat(body).contains("jvm_gc_memory_allocated_bytes_total");
        assertThat(body).contains("jvm_gc_live_data_size_bytes");
        // HikariCP connection pool
        assertThat(body).contains("hikaricp_connections_max");
        assertThat(body).contains("hikaricp_connections_active");
    }

    @Test
    @DisplayName("Only health and prometheus endpoints are exposed (NFR-09)")
    void sensitiveEndpointsAreNotExposed() throws Exception {
        mockMvc.perform(get("/actuator/env")).andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator/heapdump")).andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator/loggers")).andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator/threaddump")).andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator/mappings")).andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
