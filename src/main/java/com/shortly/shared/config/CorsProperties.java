package com.shortly.shared.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * CORS settings for the separate {@code shortly-front} client
 * (docs/requirements.md §3.6, docs/architecture.md §6c). application.properties
 * carries the default list ({@code http://localhost:5173}); {@link CorsConfig}
 * applies the same fallback for any unset value.
 */
@ConfigurationProperties(prefix = "shortly.cors")
public record CorsProperties(List<String> allowedOrigins) {
}
