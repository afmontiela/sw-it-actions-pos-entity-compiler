package org.poscompiler.core.config.rest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;
import java.util.List;

/**
 * CORS allow-list configurable para los endpoints REST del entity-compiler.
 *
 * <p>Lee la env var {@code ENTITY_COMPILER_CORS_ORIGINS} (comma-separated list de
 * orígenes HTTP permitidos). Si está vacía (default), <strong>NO</strong> registra
 * ningún mapping CORS — el comportamiento es idéntico al legacy pre-change: el browser
 * bloqueará cualquier request cross-origin, pero clientes CLI (curl, Postman, REST
 * clients) siguen funcionando sin cambio.
 *
 * <p>Cuando la lista tiene uno o más orígenes, se registra un mapping scoped
 * <strong>exclusivamente</strong> a {@code /api/convert/**} con métodos
 * {@code GET}, {@code POST}, {@code OPTIONS}. El scope deliberadamente excluye
 * {@code /actuator/**}, {@code /error} y futuros endpoints — cada endpoint que
 * necesite CORS debe declarar el suyo. Esto preserva el comportamiento legacy de
 * los probes de infra (Kubernetes/GCP uptime checks) que esperan responses sin
 * headers CORS en {@code /actuator/**}.
 *
 * <p>El {@code maxAge(3600)} cachea el preflight 1 hora para evitar que cada POST
 * dispare un OPTIONS. Si en el futuro se añaden tokens de auth con rotación,
 * considerar reducir el {@code maxAge}.
 *
 * <p>Compañero: el {@code pos-entity-monitor} ya expone {@code MONITOR_API_CORS_ORIGINS}
 * con el mismo patrón. En dev local, ambas vars deben apuntar al origen del UI
 * (típicamente {@code http://localhost:5173}) antes de arrancar los dos jars.
 */
@Configuration
public class ConversionCorsConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(ConversionCorsConfig.class);

    private final List<String> allowedOrigins;

    public ConversionCorsConfig(@Value("${ENTITY_COMPILER_CORS_ORIGINS:}") String origins) {
        this.allowedOrigins = origins == null || origins.isBlank()
                ? List.of()
                : Arrays.stream(origins.split(","))
                        .map(String::trim)
                        .filter(s -> !s.isBlank())
                        .toList();
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        if (allowedOrigins.isEmpty()) {
            log.info("CORS disabled on /api/convert/** "
                    + "(ENTITY_COMPILER_CORS_ORIGINS not set — legacy behavior preserved).");
            return;
        }
        log.info("CORS enabled on /api/convert/** for origins: {}", allowedOrigins);
        registry.addMapping("/api/convert/**")
                .allowedOrigins(allowedOrigins.toArray(new String[0]))
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }
}
