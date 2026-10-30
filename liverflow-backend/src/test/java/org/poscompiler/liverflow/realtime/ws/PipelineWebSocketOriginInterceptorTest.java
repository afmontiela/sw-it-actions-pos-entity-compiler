package org.poscompiler.liverflow.realtime.ws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.PipelineRestProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;

/**
 * Pure-unit coverage of the WebSocket Origin interceptor. The 4 cases map directly to the
 * 4 observable behaviours documented in the component Javadoc + the design D6 decision
 * (shared CORS allow-list):
 *
 * <ol>
 *   <li>Empty allow-list → permissive, any Origin passes (mirror of REST CORS default).</li>
 *   <li>Non-empty allow-list + matching Origin → pass.</li>
 *   <li>Non-empty allow-list + non-matching Origin → reject with HTTP 403.</li>
 *   <li>Non-empty allow-list + missing Origin header → reject with HTTP 403 (same bucket).</li>
 * </ol>
 */
class PipelineWebSocketOriginInterceptorTest {

    private PipelineRestProperties properties;
    private PipelineWebSocketOriginInterceptor interceptor;
    private WebSocketHandler handler;
    private HashMap<String, Object> attributes;

    @BeforeEach
    void setUp() {
        properties = new PipelineRestProperties();
        interceptor = new PipelineWebSocketOriginInterceptor(properties);
        handler = mock(WebSocketHandler.class);
        attributes = new HashMap<>();
    }

    @Test
    void emptyAllowListIsPermissiveForAnyOrigin() {
        properties.setCorsOrigins(List.of());
        ServerHttpRequest req = requestWithOrigin("http://any.example.com");
        ServerHttpResponse resp = mock(ServerHttpResponse.class);

        assertTrue(interceptor.beforeHandshake(req, resp, handler, attributes));
        // No status change should have been made.
        verify(resp, org.mockito.Mockito.never()).setStatusCode(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void allowListAllowsMatchingOrigin() {
        properties.setCorsOrigins(List.of("http://localhost:5173", "https://ui.example.com"));
        ServerHttpRequest req = requestWithOrigin("http://localhost:5173");
        ServerHttpResponse resp = mock(ServerHttpResponse.class);

        assertTrue(interceptor.beforeHandshake(req, resp, handler, attributes));
        verify(resp, org.mockito.Mockito.never()).setStatusCode(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void allowListRejectsNonMatchingOriginWithForbidden() {
        properties.setCorsOrigins(List.of("http://localhost:5173"));
        ServerHttpRequest req = requestWithOrigin("http://evil.example.com");
        ServerHttpResponse resp = mock(ServerHttpResponse.class);

        assertFalse(interceptor.beforeHandshake(req, resp, handler, attributes));
        verify(resp).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void allowListRejectsRequestWithoutOriginHeader() {
        properties.setCorsOrigins(List.of("http://localhost:5173"));
        ServerHttpRequest req = requestWithoutOrigin();
        ServerHttpResponse resp = mock(ServerHttpResponse.class);

        assertFalse(interceptor.beforeHandshake(req, resp, handler, attributes));
        verify(resp).setStatusCode(HttpStatus.FORBIDDEN);
    }

    @Test
    void afterHandshakeIsNoop() {
        ServerHttpRequest req = requestWithoutOrigin();
        ServerHttpResponse resp = mock(ServerHttpResponse.class);
        // Should not throw and should do nothing observable.
        interceptor.afterHandshake(req, resp, handler, null);
        verify(resp, org.mockito.Mockito.never()).setStatusCode(org.mockito.ArgumentMatchers.any());
    }

    // Verify the "permissive" branch has no incidental side-effect when the Origin
    // header is also missing — important because that's the common case for curl /
    // same-origin tests behind a reverse proxy.
    @Test
    void emptyAllowListAlsoAllowsMissingOrigin() {
        properties.setCorsOrigins(List.of());
        ServerHttpRequest req = requestWithoutOrigin();
        ServerHttpResponse resp = mock(ServerHttpResponse.class);

        assertTrue(interceptor.beforeHandshake(req, resp, handler, attributes));
    }

    // The default state of PipelineRestProperties (never explicitly set) is also empty-list,
    // and must behave identically. Guards against a future refactor that changes the
    // default initializer silently.
    @Test
    void defaultPropertiesAllowAnyOrigin() {
        PipelineRestProperties defaults = new PipelineRestProperties();
        PipelineWebSocketOriginInterceptor fresh = new PipelineWebSocketOriginInterceptor(defaults);
        ServerHttpRequest req = requestWithOrigin("http://whatever");
        ServerHttpResponse resp = mock(ServerHttpResponse.class);

        assertTrue(fresh.beforeHandshake(req, resp, handler, attributes));

        // Also confirms we don't fail-NPE on the default null-safe getter contract.
        assertEquals(List.of(), defaults.getCorsOrigins());
    }

    // --- helpers ---------------------------------------------------------------------

    /**
     * Mocking {@link ServerHttpRequest} directly (rather than implementing it) sidesteps
     * the churn of its interface (new abstract methods have been added over the years —
     * most recently {@code getAsyncRequestControl}). We only need {@code getHeaders()}.
     */
    private static ServerHttpRequest requestWithOrigin(String origin) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("Origin", origin);
        ServerHttpRequest req = mock(ServerHttpRequest.class);
        when(req.getHeaders()).thenReturn(headers);
        return req;
    }

    private static ServerHttpRequest requestWithoutOrigin() {
        ServerHttpRequest req = mock(ServerHttpRequest.class);
        when(req.getHeaders()).thenReturn(new HttpHeaders());
        return req;
    }
}
