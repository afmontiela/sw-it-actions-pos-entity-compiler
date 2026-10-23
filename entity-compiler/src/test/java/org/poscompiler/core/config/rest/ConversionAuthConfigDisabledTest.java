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

/**
 * Auth off (default/legacy) — sin configurar {@code ENTITY_COMPILER_AUTH_TOKEN}
 * el compiler debe aceptar requests sin header {@code Authorization}, preservando
 * el comportamiento legacy para dev loops, scripts internos y el CLI con
 * {@code -Dentity}.
 *
 * <p><strong>Insulación del {@code .env} del dev</strong>: declaramos
 * explícitamente {@code ENTITY_COMPILER_AUTH_TOKEN=} (vacío) en {@code properties}
 * para que el test no herede un valor "real" si el dev tiene uno seteado en
 * {@code entity-compiler/.env} (lo cual {@code springboot4-dotenv} carga porque
 * surefire pone {@code user.dir=entity-compiler/}).
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ENTITY_COMPILER_AUTH_TOKEN="}
)
class ConversionAuthConfigDisabledTest {

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void getRequestWithoutAuthHeaderSucceeds() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert"))
                .GET()
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode(),
                "Sin ENTITY_COMPILER_AUTH_TOKEN, el endpoint debe seguir aceptando requests sin Authorization");
    }

    @Test
    void getRequestWithIrrelevantAuthHeaderStillSucceeds() throws Exception {
        // Un header basura NO rompe nada cuando la auth está deshabilitada —
        // el interceptor ni siquiera está registrado.
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert"))
                .header("Authorization", "Basic garbage")
                .GET()
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode());
    }
}
