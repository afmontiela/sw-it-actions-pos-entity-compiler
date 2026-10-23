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

/**
 * CORS off (default/legacy) — sin configurar {@code ENTITY_COMPILER_CORS_ORIGINS}
 * el compiler NO debe emitir headers {@code Access-Control-Allow-Origin},
 * preservando el comportamiento legacy para clientes CLI (curl, Postman, REST
 * clients) que nunca necesitaron CORS.
 *
 * <p><strong>Insulación del {@code .env} del dev</strong>: declaramos
 * explícitamente {@code ENTITY_COMPILER_CORS_ORIGINS=} (vacío) en {@code properties}
 * para que el test no herede un valor "real" si el dev tiene uno seteado en
 * {@code entity-compiler/.env} (lo cual {@code springboot4-dotenv} carga porque
 * surefire pone {@code user.dir=entity-compiler/}).
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"ENTITY_COMPILER_CORS_ORIGINS="}
)
class ConversionCorsConfigDisabledTest {

    @Value("${local.server.port}")
    private int port;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void preflightResponseDoesNotIncludeCorsHeaders() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert"))
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "Content-Type")
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertFalse(response.headers().firstValue("Access-Control-Allow-Origin").isPresent(),
                "Preflight no debe traer Access-Control-Allow-Origin cuando CORS está deshabilitado");
    }

    @Test
    void getRequestWithOriginHeaderStillWorksButWithoutCorsHeader() throws Exception {
        // Un GET normal (no preflight) desde curl/Postman NO SE BLOQUEA — solo el
        // browser bloquea por falta de CORS. Confirmamos que el response es 200
        // (el endpoint sigue funcionando) y que NO viene con Access-Control-Allow-Origin.
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/convert"))
                .header("Origin", "http://localhost:5173")
                .GET()
                .timeout(Duration.ofSeconds(5))
                .build();

        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(200, response.statusCode(), "Legacy clients CLI siguen funcionando sin CORS");
        assertFalse(response.headers().firstValue("Access-Control-Allow-Origin").isPresent(),
                "Default no debe emitir headers CORS");
    }
}
