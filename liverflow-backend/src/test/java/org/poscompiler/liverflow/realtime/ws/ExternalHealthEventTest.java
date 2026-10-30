package org.poscompiler.liverflow.realtime.ws;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;

import tools.jackson.databind.json.JsonMapper;

/**
 * Wire-format pin for {@link ExternalHealthChangedEvent} and
 * {@link ExternalHealthSnapshotEvent}. Any refactor that drops a field, renames one,
 * or changes JSON ordering breaks these tests — which is the whole point.
 */
class ExternalHealthEventTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void changedEventFromFullyPopulatedStatus() {
        ExternalEndpointStatus s = new ExternalEndpointStatus(
                "estate-manager",
                ExternalEndpointStatus.Status.DOWN,
                Instant.parse("2026-10-15T10:05:00Z"),
                Instant.parse("2026-10-15T10:05:00Z")
        );
        ExternalHealthChangedEvent evt = ExternalHealthChangedEvent.from(s);
        String json = mapper.writeValueAsString(evt);
        assertEquals(
                "{\"type\":\"external-health.changed\",\"name\":\"estate-manager\",\"status\":\"DOWN\","
                        + "\"changedAt\":\"2026-10-15T10:05:00Z\",\"lastCheckedAt\":\"2026-10-15T10:05:00Z\"}",
                json);
    }

    @Test
    void changedEventStatusAlwaysUpperCaseEnumName() {
        ExternalEndpointStatus s = new ExternalEndpointStatus(
                "x",
                ExternalEndpointStatus.Status.UP,
                Instant.parse("2026-10-15T00:00:00Z"),
                Instant.parse("2026-10-15T00:00:00Z")
        );
        ExternalHealthChangedEvent evt = ExternalHealthChangedEvent.from(s);
        String json = mapper.writeValueAsString(evt);
        // status is the uppercase enum name — never lowercased.
        assertEquals(
                "{\"type\":\"external-health.changed\",\"name\":\"x\",\"status\":\"UP\","
                        + "\"changedAt\":\"2026-10-15T00:00:00Z\",\"lastCheckedAt\":\"2026-10-15T00:00:00Z\"}",
                json);
    }

    @Test
    void snapshotWithSingleEndpointInUpState() {
        ExternalEndpointStatus s = new ExternalEndpointStatus(
                "estate-manager",
                ExternalEndpointStatus.Status.UP,
                Instant.parse("2026-10-15T10:00:00Z"),
                Instant.parse("2026-10-15T09:30:00Z")
        );
        ExternalHealthSnapshotEvent evt = ExternalHealthSnapshotEvent.of(List.of(s));
        String json = mapper.writeValueAsString(evt);
        assertEquals(
                "{\"type\":\"external-health.snapshot\",\"endpoints\":[{"
                        + "\"name\":\"estate-manager\",\"status\":\"UP\","
                        + "\"lastCheckedAt\":\"2026-10-15T10:00:00Z\",\"changedAt\":\"2026-10-15T09:30:00Z\"}]}",
                json);
    }

    @Test
    void snapshotWithUnknownEndpointOmitsNullTimestamps() {
        ExternalEndpointStatus s = ExternalEndpointStatus.initial("estate-manager");
        ExternalHealthSnapshotEvent evt = ExternalHealthSnapshotEvent.of(List.of(s));
        String json = mapper.writeValueAsString(evt);
        // Both lastCheckedAt and changedAt are null for a bootstrap entry — they must be
        // OMITTED from the wire, not emitted as "null".
        assertEquals(
                "{\"type\":\"external-health.snapshot\",\"endpoints\":[{"
                        + "\"name\":\"estate-manager\",\"status\":\"UNKNOWN\"}]}",
                json);
    }

    @Test
    void snapshotEmptyEndpointsListProducesEmptyArray() {
        ExternalHealthSnapshotEvent evt = ExternalHealthSnapshotEvent.of(List.of());
        String json = mapper.writeValueAsString(evt);
        assertEquals("{\"type\":\"external-health.snapshot\",\"endpoints\":[]}", json);
    }

    @Test
    void snapshotPreservesCallerOrdering() {
        // Caller (registry) is responsible for sort order. The event just reflects it.
        ExternalEndpointStatus zeta = new ExternalEndpointStatus(
                "zeta", ExternalEndpointStatus.Status.UP,
                Instant.parse("2026-10-15T10:00:00Z"), Instant.parse("2026-10-15T10:00:00Z"));
        ExternalEndpointStatus alpha = new ExternalEndpointStatus(
                "alpha", ExternalEndpointStatus.Status.DOWN,
                Instant.parse("2026-10-15T10:00:00Z"), Instant.parse("2026-10-15T10:00:00Z"));

        ExternalHealthSnapshotEvent evt = ExternalHealthSnapshotEvent.of(List.of(zeta, alpha));
        String json = mapper.writeValueAsString(evt);
        // zeta appears first — the event itself does not reorder.
        int zetaIdx = json.indexOf("\"name\":\"zeta\"");
        int alphaIdx = json.indexOf("\"name\":\"alpha\"");
        assert zetaIdx > 0 && alphaIdx > 0 && zetaIdx < alphaIdx;
    }
}
