package org.poscompiler.liverflow.realtime.ws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/**
 * Pins down the JSON shape emitted on {@code /ws/pipeline}. The spec requires exactly
 * these three shapes (see {@code LiverFlow backend WebSocket spec}, requirement
 * "Broadcast de eventos de cambio..."), so this test is the regression guard against
 * future refactors that might accidentally rename a field, flip ordering, or expose
 * {@code null}s that the frontend doesn't expect.
 */
class PipelineChangeEventTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-10-15T14:52:00Z"), ZoneOffset.UTC);

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void runCreatedProducesExactJsonShape() {
        PipelineChangeEvent evt = PipelineChangeEvent.runCreated("34f50155-abc", FIXED_CLOCK);
        String json = mapper.writeValueAsString(evt);
        assertEquals(
                "{\"type\":\"run.created\",\"correlationId\":\"34f50155-abc\",\"updatedAt\":\"2026-10-15T14:52:00Z\"}",
                json);
        assertNull(evt.fileName(), "run.created must not carry fileName");
    }

    @Test
    void runUpdatedProducesExactJsonShape() {
        PipelineChangeEvent evt = PipelineChangeEvent.runUpdated("34f50155-abc", FIXED_CLOCK);
        String json = mapper.writeValueAsString(evt);
        assertEquals(
                "{\"type\":\"run.updated\",\"correlationId\":\"34f50155-abc\",\"updatedAt\":\"2026-10-15T14:52:00Z\"}",
                json);
        assertNull(evt.fileName());
    }

    @Test
    void itemUpdatedProducesExactJsonShapeWithFileNameFirst() {
        PipelineChangeEvent evt = PipelineChangeEvent.itemUpdated(
                "exchangeRate-abc.xml", "34f50155-abc", FIXED_CLOCK);
        String json = mapper.writeValueAsString(evt);
        // Field order matters only for human readability of the frame; the frontend parses
        // JSON by key. Still we pin the order to make raw-log inspection stable.
        assertEquals(
                "{\"type\":\"item.updated\","
                        + "\"fileName\":\"exchangeRate-abc.xml\","
                        + "\"correlationId\":\"34f50155-abc\","
                        + "\"updatedAt\":\"2026-10-15T14:52:00Z\"}",
                json);
    }

    @Test
    void itemUpdatedOmitsNullFileName() {
        // Defensive: if a caller accidentally passes a null fileName (shouldn't happen
        // in the service — fileName is checked up-stream), the JSON omits the field
        // rather than emitting fileName: null. Keeps the wire format clean.
        PipelineChangeEvent evt = PipelineChangeEvent.itemUpdated(null, "34f50155-abc", FIXED_CLOCK);
        String json = mapper.writeValueAsString(evt);
        assertEquals(
                "{\"type\":\"item.updated\",\"correlationId\":\"34f50155-abc\",\"updatedAt\":\"2026-10-15T14:52:00Z\"}",
                json);
    }

    @Test
    void topicDerivesFromTypePrefix() {
        assertEquals("runs", PipelineChangeEvent.runCreated("cid", FIXED_CLOCK).topic());
        assertEquals("runs", PipelineChangeEvent.runUpdated("cid", FIXED_CLOCK).topic());
        assertEquals("items", PipelineChangeEvent.itemUpdated("f", "cid", FIXED_CLOCK).topic());
    }

    @Test
    void topicThrowsOnUnknownType() {
        PipelineChangeEvent evt = new PipelineChangeEvent("unknown.type", null, "cid", "2026-10-15T14:52:00Z");
        assertThrows(IllegalStateException.class, evt::topic);
    }

    @Test
    void defaultClockUsesSystemUtc() {
        // Smoke: factories without an explicit Clock still produce a well-formed ISO
        // string ending in Z (UTC).
        String ts = PipelineChangeEvent.runUpdated("cid").updatedAt();
        assertEquals('Z', ts.charAt(ts.length() - 1), "updatedAt must end in Z (UTC)");
    }
}
