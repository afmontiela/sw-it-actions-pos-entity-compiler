package org.poscompiler.core.config.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CORS enabled — con {@code ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173}
 * el compiler debe:
 * <ol>
 *   <li>Emitir {@code Access-Control-Allow-Origin: http://localhost:5173} en el preflight.</li>
 *   <li>Reject (sin header de allow-origin) orígenes no listados.</li>
 *   <li>Scope limitado: el mapping solo cubre {@code /api/convert/**}. Un endpoint fuera
 *       del scope (p.ej. {@code /other/path}) NO debe recibir headers CORS, aun con
 *       Origin whitelisted.</li>
 * </ol>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ENTITY_COMPILER_CORS_ORIGINS=http://localhost:5173"}
)
class ConversionCorsConfigEnabledTest {

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void preflightAllowsConfiguredOrigin() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert/exchangerate"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "Content-Type")
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() == 200 || response.statusCode() == 204,
                "Preflight debe responder 2xx, fue " + response.statusCode());
        assertEquals("http://localhost:5173",
                response.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
        assertTrue(response.headers().firstValue("Access-Control-Allow-Methods")
                .orElse("").contains("POST"));
    }

    @Test
    void preflightRejectsNonWhitelistedOrigin() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert/exchangerate"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "https://evil.example.com")
                .header("Access-Control-Request-Method", "POST")
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        // Spring MVC devuelve 403 (CorsConfiguration.rejected) o 200 sin header de allow-origin
        // dependiendo del strategy; lo crítico es que el header NO esté presente, lo que
        // provoca que el browser bloquee en el client-side.
        assertFalse(
                "https://evil.example.com".equals(
                        response.headers().firstValue("Access-Control-Allow-Origin").orElse("")),
                "Un origen no whitelisted NO debe recibir Access-Control-Allow-Origin con su valor");
    }

    @Test
    void scopeOnlyCoversApiConvertPrefix() throws Exception {
        // Un path fuera de /api/convert/** (aquí /not-mapped) devuelve 404 por default
        // de Spring. El punto es: aun con Origin whitelisted, el response NO trae
        // Access-Control-Allow-Origin porque el mapping es scoped a /api/convert/**.
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/not-mapped"))
                .header("Origin", "http://localhost:5173")
                .GET()
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertFalse(response.headers().firstValue("Access-Control-Allow-Origin").isPresent(),
                "Endpoints fuera de /api/convert/** NO deben traer headers CORS");
    }
}
