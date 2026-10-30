package org.poscompiler.liverflow.probing.infra;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import org.poscompiler.liverflow.probing.core.port.out.ExternalEndpointProberPort;
import org.poscompiler.liverflow.probing.core.port.out.ProbeOutcome;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Infrastructure adapter for {@link ExternalEndpointProberPort}. Executes a single
 * {@code HttpClient.send(...)} and classifies the technical primitive (HTTP response
 * received vs network-level exception). ZERO knowledge of the registry, event publisher,
 * scheduler, bootstrap-vs-transition, dedupe, or WARN rate-limit — all of those live in
 * {@code application.ProbeExternalEndpointService}, which calls this port and decides
 * what the outcome means semantically.
 *
 * <p>Guarded by {@code monitor.ws.enabled}: when {@code false} the bean is NOT
 * instantiated and the application service is also disabled, so there is no dangling
 * injection failure. When the flag is removed from the environment it defaults to
 * {@code true} (same as the service and the autoconfig).
 *
 * <p>Error message format (byte-exact — pins the previously-public behavior of
 * {@code ExternalHealthProber.probe}):
 *
 * <ul>
 *   <li>{@link HttpTimeoutException} ⇒ {@code "timeout after Xms"} where {@code X} is
 *       {@code timeout.toMillis()}.</li>
 *   <li>{@link IOException} (any other I/O failure) ⇒
 *       {@code "I/O error: <SimpleName>: <message>"}, e.g.
 *       {@code "I/O error: ConnectException: Connection refused"}.</li>
 *   <li>{@link InterruptedException} ⇒ {@code "interrupted"}, with the interrupt flag
 *       restored on the current thread.</li>
 *   <li>{@link IllegalArgumentException} from {@link URI#create(String)} ⇒
 *       {@code "invalid URL: <mensaje>"}.</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
public class HttpExternalEndpointProberAdapter implements ExternalEndpointProberPort {

    private final HttpClient httpClient;

    public HttpExternalEndpointProberAdapter(
            @Qualifier(ExternalHealthAutoConfiguration.HTTP_CLIENT_BEAN_NAME) HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public ProbeOutcome probe(String name, String url, Duration timeout) {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .GET()
                    .build();
        } catch (IllegalArgumentException e) {
            return ProbeOutcome.down("invalid URL: " + e.getMessage());
        }
        try {
            httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            return ProbeOutcome.up();
        } catch (HttpTimeoutException e) {
            return ProbeOutcome.down("timeout after " + timeout.toMillis() + "ms");
        } catch (IOException e) {
            return ProbeOutcome.down("I/O error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ProbeOutcome.down("interrupted");
        }
    }
}
