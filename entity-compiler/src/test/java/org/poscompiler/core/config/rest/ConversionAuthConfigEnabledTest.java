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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Auth enabled — con {@code ENTITY_COMPILER_AUTH_TOKEN=Basic ZGV2OmRldg==}
 * el compiler debe:
 * <ol>
 *   <li>Devolver 401 cuando no viene el header {@code Authorization}.</li>
 *   <li>Devolver 401 cuando el token no coincide (sea Basic con otra password,
 *       sea un scheme distinto, sea garbage).</li>
 *   <li>Devolver 200 cuando el header coincide EXACTAMENTE con el valor esperado.</li>
 *   <li>Permitir el preflight {@code OPTIONS} sin header (si no, el browser aborta
 *       cualquier POST cross-origin).</li>
 *   <li>Emitir {@code WWW-Authenticate: Basic realm="entity-compiler"} en los 401
 *       para que clientes HTTP (curl --user, Postman) sepan qué scheme ofrecer.</li>
 * </ol>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ENTITY_COMPILER_AUTH_TOKEN=Basic ZGV2OmRldg=="}
)
class ConversionAuthConfigEnabledTest {

    /** Token esperado — mismo literal que la env property del @SpringBootTest. */
    private static final String EXPECTED_TOKEN = "Basic ZGV2OmRldg==";

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void getWithoutAuthReturns401WithJsonBodyAndWwwAuthenticate() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert"))
                .GET()
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(401, response.statusCode());
        assertTrue(response.body().contains("UNAUTHORIZED"),
                "El body del 401 debe traer el shape JSON {error,message}, fue: " + response.body());
        assertTrue(
                response.headers().firstValue("WWW-Authenticate").orElse("").contains("Basic"),
                "El 401 debe incluir WWW-Authenticate: Basic realm=\"...\"");
    }

    @Test
    void getWithWrongTokenReturns401() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert"))
                .header("Authorization", "Basic WRONGBASE64==")
                .GET()
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(401, response.statusCode());
    }

    @Test
    void getWithWrongSchemeReturns401() throws Exception {
        // "Bearer ..." nunca coincide con "Basic ..." aunque la segunda parte sea idéntica.
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert"))
                .header("Authorization", "Bearer ZGV2OmRldg==")
                .GET()
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(401, response.statusCode());
    }

    @Test
    void getWithCorrectTokenSucceeds() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert"))
                .header("Authorization", EXPECTED_TOKEN)
                .GET()
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode(),
                "Con token correcto, el endpoint debe funcionar como siempre");
    }

    @Test
    void preflightOptionsBypassesAuth() throws Exception {
        // El browser NUNCA envía Authorization en el preflight; si el interceptor
        // rechazara OPTIONS, el POST posterior ni siquiera se intentaría.
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert/exchangerate"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        // 200/204 es correcto; 401 significaría que el interceptor pisó el preflight.
        assertTrue(response.statusCode() == 200 || response.statusCode() == 204,
                "El preflight OPTIONS NO debe caer al interceptor de auth, fue " + response.statusCode());
    }
}
