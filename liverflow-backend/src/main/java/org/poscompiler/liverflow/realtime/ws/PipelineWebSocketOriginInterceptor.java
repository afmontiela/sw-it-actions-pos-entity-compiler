package org.poscompiler.liverflow.realtime.ws;

import java.util.List;
import java.util.Map;

import org.poscompiler.liverflow.shared.PipelineRestProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Validates the {@code Origin} header of the incoming WebSocket upgrade request against
 * the SAME {@code monitor.api.cors-origins} list that gates the REST endpoints. Rationale
 * (design D6): a single operator-managed env var covers both REST (CORS) and WS (Origin
 * check), eliminating the risk of divergent config.
 *
 * <p>When the list is empty (default), the interceptor is permissive and allows ANY
 * {@code Origin} — consistent with the REST default of "CORS off, infra protects the
 * perimeter". When the list has entries, the interceptor rejects the handshake with
 * {@code HTTP 403} if the request's {@code Origin} is not in the list (and logs a WARN
 * identifying the offending origin — useful during ops to catch misconfigured proxies).
 */
public class PipelineWebSocketOriginInterceptor implements HandshakeInterceptor {

    private static final Logger log = LoggerFactory.getLogger(PipelineWebSocketOriginInterceptor.class);

    private final PipelineRestProperties properties;

    public PipelineWebSocketOriginInterceptor(PipelineRestProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        List<String> allowed = properties.getCorsOrigins();
        if (allowed == null || allowed.isEmpty()) {
            // Permissive default — mirror of PipelineCorsConfig behaviour.
            return true;
        }
        String origin = firstOrigin(request);
        if (origin != null && allowed.contains(origin)) {
            return true;
        }
        log.warn("WebSocket handshake rejected: origin={} not in monitor.api.cors-origins (allowed={})",
                origin, allowed);
        response.setStatusCode(HttpStatus.FORBIDDEN);
        return false;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // nothing to clean up
    }

    private static String firstOrigin(ServerHttpRequest request) {
        List<String> values = request.getHeaders().get("Origin");
        if (values == null || values.isEmpty()) {
            return null;
        }
        return values.get(0);
    }
}
