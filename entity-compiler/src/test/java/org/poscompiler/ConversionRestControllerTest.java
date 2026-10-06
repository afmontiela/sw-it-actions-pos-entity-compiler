package org.poscompiler;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests for the REST conversion API, validated end-to-end
 * against a real embedded server with the exchange rate entity.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConversionRestControllerTest {

    @Value("${local.server.port}")
    private int port;

    private static final String EXCHANGE_RATE_DAT =
            "\"US\",\"16.94\",\"1\"\n\"EU\",\"20.5\",\"1\"\n";

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    @Test
    void listsSupportedEntities() throws Exception {
        HttpResponse<String> response = send("GET", "/api/convert", null);

        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("exchangerate"));
    }

    @Test
    void convertsExchangeRateDatToXml() throws Exception {
        HttpResponse<String> response = send("POST", "/api/convert/exchangerate", EXCHANGE_RATE_DAT);

        assertEquals(200, response.statusCode());
        assertEquals("application/xml", response.headers().firstValue("Content-Type").orElse(""));
        assertTrue(response.body().contains("MXN"));
        assertTrue(response.body().contains("USD"));

        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var doc = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(response.body().getBytes(StandardCharsets.UTF_8)));
        assertEquals("Batch", doc.getDocumentElement().getLocalName());
    }

    @Test
    void returns404ForUnknownEntity() throws Exception {
        HttpResponse<String> response = send("POST", "/api/convert/unknown", EXCHANGE_RATE_DAT);

        assertEquals(404, response.statusCode());
    }

    @Test
    void returns400ForEmptyBody() throws Exception {
        HttpResponse<String> response = send("POST", "/api/convert/exchangerate", "");

        assertEquals(400, response.statusCode());
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(60));

        if ("POST".equals(method)) {
            request = request.header("Content-Type", "text/plain")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            request = request.GET();
        }

        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
