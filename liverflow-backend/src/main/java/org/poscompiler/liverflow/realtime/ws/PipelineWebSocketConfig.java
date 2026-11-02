package org.poscompiler.liverflow.realtime.ws;

import jakarta.annotation.PostConstruct;

import org.poscompiler.liverflow.shared.PipelineRestProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Registers the {@code /ws/pipeline} endpoint — but ONLY when
 * {@code monitor.ws.enabled=true} (the default). Flipping the env var to {@code false}
 * disables bean registration, which means the Tomcat upgrade routing never knows about
 * the path and a client sees {@code HTTP 404}. See design D7.
 *
 * <p>The companion no-op logger {@link WebSocketDisabledLogger} below runs when the flag
 * is {@code false} to make the operator-visible state explicit at startup ("don't go
 * hunting for /ws/pipeline in the logs — the flag is off"). Both logging paths exist on
 * purpose: the operator always sees exactly one of them at startup, so a silent misconfig
 * can't ship undetected.
 */
@Configuration
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "true", matchIfMissing = true)
@EnableWebSocket
public class PipelineWebSocketConfig implements WebSocketConfigurer {

    private static final Logger log = LoggerFactory.getLogger(PipelineWebSocketConfig.class);
    public static final String ENDPOINT_PATH = "/ws/pipeline";

    private final PipelineWebSocketHandler handler;
    private final PipelineRestProperties restProperties;

    public PipelineWebSocketConfig(PipelineWebSocketHandler handler,
                                   PipelineRestProperties restProperties) {
        this.handler = handler;
        this.restProperties = restProperties;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // `setAllowedOriginPatterns("*")` is required to allow the HandshakeInterceptor to
        // run; otherwise Spring's built-in Origin check rejects before we can read the
        // header ourselves. We then enforce the configured list in the interceptor.
        registry.addHandler(handler, ENDPOINT_PATH)
                .addInterceptors(new PipelineWebSocketOriginInterceptor(restProperties))
                .setAllowedOriginPatterns("*");
    }

    @PostConstruct
    void logEnabled() {
        log.info("WebSocket endpoint enabled on {} (monitor.ws.enabled=true)", ENDPOINT_PATH);
    }
}
