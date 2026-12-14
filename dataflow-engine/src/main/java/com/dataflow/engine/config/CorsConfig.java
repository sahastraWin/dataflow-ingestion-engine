package com.dataflow.engine.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * ============================================================
 * CorsConfig — Cross-Origin Resource Sharing Configuration
 * ============================================================
 *
 * WHY THIS CLASS EXISTS:
 *
 * Browsers block JavaScript from calling an API on a different
 * "origin" (scheme + host + port) than the page itself, unless
 * that API explicitly opts in via CORS response headers.
 *
 * This matters the moment the frontend (index.html/app.js) is
 * served from a different place than this Spring Boot backend —
 * for example:
 *   - Frontend on Netlify/Vercel/GitHub Pages, backend on Render
 *   - Frontend opened directly from disk (file://), backend on localhost:8080
 *   - Frontend on localhost:5500 (Live Server), backend on localhost:8080
 *
 * If the frontend is served BY this same Spring Boot app (i.e. the
 * files in src/main/resources/static/), everything is same-origin
 * and this config isn't strictly needed — but it's harmless to
 * leave enabled either way.
 *
 * ============================================================
 * CONFIGURATION
 * ============================================================
 * Allowed origins are read from the `dataflow.cors.allowed-origins`
 * property (see application.properties), which can be overridden
 * with the CORS_ALLOWED_ORIGINS environment variable — a comma
 * separated list, e.g.:
 *
 *   CORS_ALLOWED_ORIGINS=https://my-frontend.netlify.app,http://localhost:5500
 *
 * The default value "*" (allow any origin) is convenient for local
 * testing and demos but should be tightened to your real frontend
 * URL(s) before sharing a deployed backend publicly.
 * ============================================================
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Value("${dataflow.cors.allowed-origins:*}")
    private String allowedOrigins;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        String[] origins = allowedOrigins.split(",");

        registry.addMapping("/api/**")
                .allowedOrigins(origins)
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("X-RateLimit-Limit", "X-RateLimit-Remaining", "X-RateLimit-Reset", "Location")
                .allowCredentials(false)
                .maxAge(3600);

        registry.addMapping("/actuator/**")
                .allowedOrigins(origins)
                .allowedMethods("GET", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(false)
                .maxAge(3600);
    }
}
