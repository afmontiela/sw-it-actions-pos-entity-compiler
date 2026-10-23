package org.poscompiler.core.config.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Spring MVC {@link HandlerInterceptor} que exige un header {@code Authorization}
 * con un token exacto para toda request a {@code /api/convert/**}.
 *
 * <p>Diseño:
 * <ul>
 *   <li>Si {@code expectedToken} es {@code null}/blank → se asume que el filtro
 *       NO se registró (ver {@link ConversionAuthConfig}); este interceptor
 *       nunca se invoca en ese caso.</li>
 *   <li>Requests {@code OPTIONS} (preflight de CORS) se dejan pasar sin
 *       verificar — el browser nunca envía {@code Authorization} en el preflight.
 *       Si la validación corriera también sobre OPTIONS, el preflight fallaría
 *       con 401 y el browser abortaría la request real.</li>
 *   <li>Comparación en tiempo constante vía {@link MessageDigest#isEqual(byte[], byte[])}
 *       para evitar timing side-channel attacks sobre el token.</li>
 *   <li>En caso de falla devuelve JSON {@code {error,message}} + status 401
 *       con header {@code WWW-Authenticate: Basic realm="entity-compiler"} para
 *       que clientes HTTP (curl/Postman) sepan qué scheme ofrecer.</li>
 * </ul>
 *
 * <p>El interceptor <strong>no imprime el token</strong> en los logs — ni cuando
 * la auth pasa, ni cuando falla. La única señal de arranque la emite
 * {@link ConversionAuthConfig} con "enabled/disabled", sin exponer el valor.
 */
public class ConversionAuthInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ConversionAuthInterceptor.class);

    private static final String AUTH_HEADER = "Authorization";
    private static final String UNAUTH_BODY_MISSING = "{\"error\":\"UNAUTHORIZED\","
            + "\"message\":\"Missing Authorization header. Entity-compiler requires a valid token.\"}";
    private static final String UNAUTH_BODY_INVALID = "{\"error\":\"UNAUTHORIZED\","
            + "\"message\":\"Invalid Authorization token.\"}";

    private final byte[] expectedTokenBytes;

    public ConversionAuthInterceptor(String expectedToken) {
        if (expectedToken == null || expectedToken.isBlank()) {
            throw new IllegalArgumentException(
                    "expectedToken must be non-blank; register the interceptor only when "
                            + "ENTITY_COMPILER_AUTH_TOKEN is set.");
        }
        this.expectedTokenBytes = expectedToken.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        // Preflight CORS no lleva Authorization — dejar pasar.
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String provided = request.getHeader(AUTH_HEADER);
        if (provided == null || provided.isBlank()) {
            writeUnauthorized(response, UNAUTH_BODY_MISSING);
            log.warn("401 on {} {} — missing Authorization header",
                    request.getMethod(), request.getRequestURI());
            return false;
        }

        byte[] providedBytes = provided.getBytes(StandardCharsets.UTF_8);
        // MessageDigest.isEqual hace comparación constant-time cuando los
        // arreglos tienen el mismo tamaño; para tamaños distintos corta temprano
        // pero NO revela más info útil que "el token no coincide".
        if (!MessageDigest.isEqual(providedBytes, expectedTokenBytes)) {
            writeUnauthorized(response, UNAUTH_BODY_INVALID);
            log.warn("401 on {} {} — invalid Authorization token",
                    request.getMethod(), request.getRequestURI());
            return false;
        }

        return true;
    }

    private static void writeUnauthorized(HttpServletResponse response, String body) throws java.io.IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("WWW-Authenticate", "Basic realm=\"entity-compiler\"");
        response.getWriter().write(body);
    }
}
