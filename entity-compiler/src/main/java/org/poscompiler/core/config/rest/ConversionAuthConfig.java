package org.poscompiler.core.config.rest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Auth allow-list configurable para los endpoints REST del entity-compiler.
 *
 * <p>Lee la env var {@code ENTITY_COMPILER_AUTH_TOKEN} y, si está presente,
 * registra un {@link ConversionAuthInterceptor} scoped <strong>exclusivamente</strong>
 * a {@code /api/convert/**}. El token esperado es el valor <strong>completo</strong>
 * del header {@code Authorization} que el cliente debe enviar — típicamente
 * {@code Basic <base64(user:pass)>} para alinear con el patrón que usa
 * {@code API_AUTH} hacia Enactor (outbound).
 *
 * <p>Si la env var está vacía (default), el interceptor <strong>NO se registra</strong>
 * y el comportamiento es idéntico al legacy pre-change — cualquier caller puede
 * invocar los endpoints. Esto preserva la compatibilidad hacia atrás con dev loops,
 * scripts internos y el flujo CLI de {@code -Dentity}.
 *
 * <p>Scope: deliberadamente limitado a {@code /api/convert/**}. Los endpoints
 * {@code /actuator/**} y {@code /error} <strong>nunca</strong> reciben el
 * interceptor para no romper probes de infra ni el manejo global de errores de
 * Spring. Si en el futuro se añade un endpoint que también deba protegerse,
 * extender la lista en {@link #addInterceptors(InterceptorRegistry)}.
 *
 * <p>Loglines al arranque (una u otra, nunca ambas):
 * <pre>
 *   Auth enabled on /api/convert/** (ENTITY_COMPILER_AUTH_TOKEN provided)
 *   Auth disabled on /api/convert/** (ENTITY_COMPILER_AUTH_TOKEN not set — legacy behavior preserved).
 * </pre>
 * El valor del token NUNCA se emite — ni completo, ni hashed, ni truncado.
 */
@Configuration
public class ConversionAuthConfig implements WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(ConversionAuthConfig.class);

    private final String token;

    public ConversionAuthConfig(@Value("${ENTITY_COMPILER_AUTH_TOKEN:}") String token) {
        this.token = token == null ? "" : token.trim();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (token.isBlank()) {
            log.info("Auth disabled on /api/convert/** "
                    + "(ENTITY_COMPILER_AUTH_TOKEN not set — legacy behavior preserved).");
            return;
        }
        log.info("Auth enabled on /api/convert/** (ENTITY_COMPILER_AUTH_TOKEN provided)");
        registry.addInterceptor(new ConversionAuthInterceptor(token))
                .addPathPatterns("/api/convert/**");
    }
}
