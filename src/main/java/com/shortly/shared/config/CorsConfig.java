package com.shortly.shared.config;

import java.util.List;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * CORS for the separate {@code shortly-front} client (docs/requirements.md §3.6,
 * docs/architecture.md §6c). Only the link management API ({@code /api/**}) is
 * reachable cross-origin; redirects ({@code GET /{code}}) are browser navigations
 * and actuator endpoints stay same-origin. No credentials, no wildcard origin.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CorsProperties.class)
public class CorsConfig implements WebMvcConfigurer {

    static final List<String> DEFAULT_ALLOWED_ORIGINS = List.of("http://localhost:5173");

    private final List<String> allowedOrigins;

    public CorsConfig(CorsProperties properties) {
        List<String> configured = properties.allowedOrigins();
        this.allowedOrigins = configured != null && !configured.isEmpty()
                ? List.copyOf(configured)
                : DEFAULT_ALLOWED_ORIGINS;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(allowedOrigins.toArray(String[]::new))
                .allowedMethods("GET", "POST", "DELETE")
                .allowedHeaders("Content-Type", "Accept")
                .maxAge(3600);
    }
}
