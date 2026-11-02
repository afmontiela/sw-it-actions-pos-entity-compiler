package org.poscompiler.liverflow.realtime.ws;

import jakarta.annotation.PostConstruct;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Mirror of {@link PipelineWebSocketConfig} — runs ONLY when {@code monitor.ws.enabled=false}
 * so the operator always sees exactly one definitive line at startup declaring the state
 * of the WebSocket endpoint. Without this, flipping the flag to {@code false} would be
 * silently invisible in logs (the config bean just wouldn't register) and operators could
 * waste time hunting for "why isn't the WS working".
 */
@Component
@ConditionalOnProperty(name = "monitor.ws.enabled", havingValue = "false")
public class PipelineWebSocketDisabledLogger {

    private static final Logger log = LoggerFactory.getLogger(PipelineWebSocketDisabledLogger.class);

    @PostConstruct
    void logDisabled() {
        log.info("WebSocket endpoint DISABLED (monitor.ws.enabled=false). "
                + "UI clients will fall back to REST polling.");
    }
}
