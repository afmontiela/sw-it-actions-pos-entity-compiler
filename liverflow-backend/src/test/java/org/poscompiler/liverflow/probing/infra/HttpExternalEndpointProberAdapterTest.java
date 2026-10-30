package org.poscompiler.liverflow.probing.infra;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.time.Duration;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.probing.core.port.out.ProbeOutcome;

/**
 * Direct-against-reality test for {@link HttpExternalEndpointProberAdapter}. Uses a
 * local {@link HttpServer} ({@code com.sun.net.httpserver}) for the happy-path probe
 * and a reserved closed port for the failure path. This is the ONLY place in the module
 * that exercises the real {@link HttpClient#send} integration; the
 * {@code ProbeExternalEndpointService} tests stub the port with canned outcomes.
 *
 * <p>Fase 7 extracted this adapter from the previous monolithic
 * {@code ExternalHealthProber}, so these 2 scenarios are the compensating coverage for
 * the HTTP I/O that no longer lives inside the service.
 */
class HttpExternalEndpointProberAdapterTest {

    private HttpServer server;
    private int port;
    private HttpClient httpClient;
    private HttpExternalEndpointProberAdapter adapter;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.createContext("/ok", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        adapter = new HttpExternalEndpointProberAdapter(httpClient);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void probeHttpEndpointReturnsUp() {
        ProbeOutcome outcome = adapter.probe(
                "test",
                "http://127.0.0.1:" + port + "/ok",
                Duration.ofMillis(1000));

        assertSame(ProbeOutcome.Status.UP, outcome.status());
        assertNull(outcome.errorMessage(), "UP must not carry an error message");
    }

    @Test
    void probeClosedPortReturnsDownWithIoError() {
        // Port 1 is reserved and almost always closed; TCP connection fails fast.
        ProbeOutcome outcome = adapter.probe(
                "test",
                "http://127.0.0.1:1/",
                Duration.ofMillis(1000));

        assertSame(ProbeOutcome.Status.DOWN, outcome.status());
        assertTrue(outcome.errorMessage().startsWith("I/O error:"),
                "expected 'I/O error:' prefix, got: " + outcome.errorMessage());
    }
}
