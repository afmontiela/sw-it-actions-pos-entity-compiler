package org.poscompiler.liverflow.realtime.ws;

import java.time.format.DateTimeFormatter;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;

/**
 * Wire frame emitted on the {@code external-health} WebSocket topic when the status of
 * a registered external endpoint transitions (UP↔DOWN). The initial bootstrap probe
 * (UNKNOWN → UP|DOWN) does NOT emit this frame — it's reflected in the next snapshot
 * only. See {@code add-monitor-estate-manager-healthcheck} design D7 + D8.
 *
 * <p>Wire shape (stable — any change requires an UI sync):
 * <pre>{@code
 * {
 *   "type": "external-health.changed",
 *   "name": "estate-manager",
 *   "status": "DOWN",
 *   "changedAt": "2026-10-15T10:05:00Z",
 *   "lastCheckedAt": "2026-10-15T10:05:00Z"
 * }
 * }</pre>
 *
 * <p>Timestamps are pre-formatted ISO-8601 UTC strings (with {@code Z} suffix) to be
 * independent of the Jackson time module used by the serializer.
 */
@JsonInclude(Include.NON_NULL)
@JsonPropertyOrder({"type", "name", "status", "changedAt", "lastCheckedAt"})
public record ExternalHealthChangedEvent(
        String type,
        String name,
        String status,
        String changedAt,
        String lastCheckedAt
) {

    public static final String TYPE = "external-health.changed";
    public static final String TOPIC = "external-health";

    /**
     * Build the frame from a registry snapshot of the endpoint. The caller must have
     * already determined that the transition is REAL (not bootstrap); the broadcaster
     * is the arbiter of "should I emit this?".
     */
    public static ExternalHealthChangedEvent from(ExternalEndpointStatus status) {
        return new ExternalHealthChangedEvent(
                TYPE,
                status.name(),
                status.status().name(),
                status.changedAt() == null ? null : DateTimeFormatter.ISO_INSTANT.format(status.changedAt()),
                status.lastCheckedAt() == null ? null : DateTimeFormatter.ISO_INSTANT.format(status.lastCheckedAt())
        );
    }
}
