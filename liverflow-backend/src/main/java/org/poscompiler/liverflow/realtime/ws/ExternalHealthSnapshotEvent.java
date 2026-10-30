package org.poscompiler.liverflow.realtime.ws;

import java.time.format.DateTimeFormatter;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;

/**
 * Wire frame sent to a single session the moment it subscribes to the
 * {@code external-health} topic. Carries the CURRENT status of every registered endpoint
 * (including those still in {@code UNKNOWN}) so the client can paint the initial state
 * without a parallel REST round-trip (design D2).
 *
 * <p>Wire shape (stable):
 * <pre>{@code
 * {
 *   "type": "external-health.snapshot",
 *   "endpoints": [
 *     {
 *       "name": "estate-manager",
 *       "status": "UP",
 *       "lastCheckedAt": "2026-10-15T10:00:00Z",
 *       "changedAt": "2026-10-15T09:30:00Z"
 *     }
 *   ]
 * }
 * }</pre>
 *
 * <p>{@code endpoints} is always present as an array (never {@code null}); an empty
 * array is a valid wire value meaning "no external endpoints are configured".
 */
@JsonInclude(Include.NON_NULL)
@JsonPropertyOrder({"type", "endpoints"})
public record ExternalHealthSnapshotEvent(
        String type,
        List<Entry> endpoints
) {

    public static final String TYPE = "external-health.snapshot";

    @JsonInclude(Include.NON_NULL)
    @JsonPropertyOrder({"name", "status", "lastCheckedAt", "changedAt"})
    public record Entry(
            String name,
            String status,
            String lastCheckedAt,
            String changedAt
    ) {
        public static Entry from(ExternalEndpointStatus s) {
            return new Entry(
                    s.name(),
                    s.status().name(),
                    s.lastCheckedAt() == null ? null : DateTimeFormatter.ISO_INSTANT.format(s.lastCheckedAt()),
                    s.changedAt() == null ? null : DateTimeFormatter.ISO_INSTANT.format(s.changedAt())
            );
        }
    }

    public static ExternalHealthSnapshotEvent of(List<ExternalEndpointStatus> endpoints) {
        return new ExternalHealthSnapshotEvent(
                TYPE,
                endpoints.stream().map(Entry::from).toList()
        );
    }
}
