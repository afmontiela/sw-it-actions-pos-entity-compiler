package org.poscompiler.liverflow.realtime.ws;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the pipeline WebSocket layer. Single feature flag that gates the
 * entire realtime subsystem: when {@code false}, the {@code /ws/pipeline} endpoint is not
 * registered (handshake returns {@code 404}) and both
 * {@link org.poscompiler.liverflow.realtime.infra.WebSocketSessionRegistry} and
 * {@link org.poscompiler.liverflow.realtime.infra.PipelineChangeBroadcasterAdapter}
 * short-circuit to a no-op so {@link org.poscompiler.liverflow.ingestion.application.IngestEventService}
 * incurs zero overhead per Mongo write.
 *
 * <ul>
 *   <li>{@code monitor.ws.enabled} — master switch, default {@code true}. Bound to env var
 *       {@code MONITOR_WS_ENABLED} via the {@code ${MONITOR_WS_ENABLED:true}} placeholder in
 *       {@code application.yml}.</li>
 * </ul>
 *
 * Rationale for the {@code true} default: zero config for the happy path. Operators who
 * need to disable the feature flip the env to {@code false} without a code change.
 */
@ConfigurationProperties(prefix = "monitor.ws")
public class PipelineWsProperties {

    /** Master switch for the WebSocket subsystem. Default {@code true}. */
    private boolean enabled = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
