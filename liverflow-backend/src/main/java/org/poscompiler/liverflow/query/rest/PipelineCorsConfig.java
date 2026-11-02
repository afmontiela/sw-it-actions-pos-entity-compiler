package org.poscompiler.liverflow.query.rest;
import org.poscompiler.liverflow.shared.PipelineRestProperties;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Registers CORS mappings for {@code /api/pipeline/**} ONLY when the operator opts in by
 * populating {@code monitor.api.cors-origins} (env {@code MONITOR_API_CORS_ORIGINS}).
 *
 * <p>Default behavior is CORS OFF — a browser hitting the API from a disallowed origin
 * gets no {@code Access-Control-Allow-Origin} header and the browser blocks the response,
 * which is the desired behavior for a monitor that today has no bundled frontend. When
 * the env var is set to a comma-separated list, each origin is whitelisted and the mapping
 * covers {@code GET}/{@code OPTIONS} only (no mutating methods — the API is read-only).
 *
 * <p>The mapping is scoped tight to {@code /api/pipeline/**}, so {@code /actuator/**} is
 * never touched and keeps the Spring Boot default (no CORS headers). This is deliberate
 * — infra probes should hit actuator server-side only.
 */
@Configuration
public class PipelineCorsConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(PipelineCorsConfig.class);

    private final PipelineRestProperties properties;

    public PipelineCorsConfig(PipelineRestProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (properties.getCorsOrigins() == null || properties.getCorsOrigins().isEmpty()) {
            log.info("CORS disabled for /api/pipeline/** (monitor.api.cors-origins is empty)");
            return;
        }
        String[] origins = properties.getCorsOrigins().toArray(new String[0]);
        log.info("CORS enabled for /api/pipeline/** with allowed origins: {}",
                String.join(", ", origins));
        registry.addMapping("/api/pipeline/**")
                .allowedOrigins(origins)
                .allowedMethods("GET", "OPTIONS")
                .allowedHeaders("Content-Type")
                .maxAge(3600);
    }
}
