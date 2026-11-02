package org.poscompiler.liverflow.ingestion.infra.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;

/**
 * Pure JUnit 5 unit tests for {@link PipelineItemDocumentMapper}. Covers:
 * <ul>
 *   <li>Round-trip equality via the record's structural equals, for each of the 4
 *       {@link PipelineItemStatus} values.</li>
 *   <li>Null handling at the top-level and at nested record level.</li>
 *   <li>{@code Parsed.eventId} and {@code Response.eventId}: hex ↔ {@code ObjectId}
 *       round-trip, with populated and null variants.</li>
 *   <li>{@code responses[]} empty vs. populated and order preservation.</li>
 * </ul>
 */
class PipelineItemDocumentMapperTest {

    private final PipelineItemDocumentMapper mapper = new PipelineItemDocumentMapper();

    @Test
    void roundTripStatusParsed() {
        assertRoundTripForStatus(PipelineItemStatus.PARSED);
    }

    @Test
    void roundTripStatusParsedPending() {
        assertRoundTripForStatus(PipelineItemStatus.PARSED_PENDING);
    }

    @Test
    void roundTripStatusAccepted() {
        assertRoundTripForStatus(PipelineItemStatus.ACCEPTED);
    }

    @Test
    void roundTripStatusRejected() {
        assertRoundTripForStatus(PipelineItemStatus.REJECTED);
    }

    @Test
    void nullCoreMapsToNullDocument() {
        assertNull(mapper.toDocument(null));
    }

    @Test
    void nullDocumentMapsToNullCore() {
        assertNull(mapper.toCore(null));
    }

    @Test
    void parsedPendingItemHasNullParsedSlotRoundTripped() {
        PipelineItem.Response r = new PipelineItem.Response(
                "resp-1", Instant.parse("2026-10-16T12:00:00Z"), 1, new ObjectId().toHexString());

        PipelineItem original = new PipelineItem(
                "file-pending.xml",
                null,                           // correlationId null (joins later)
                null,                           // entity null
                null,                           // parsed null (response arrived first)
                List.of(r),
                1,
                PipelineItemStatus.PARSED_PENDING,
                Instant.parse("2026-10-16T12:00:00Z"));

        PipelineItem roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(original, roundTripped);
        assertNull(roundTripped.parsed());
    }

    @Test
    void parsedEventIdHexRoundTripIsStable() {
        String hex = new ObjectId().toHexString();
        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                "msg-parsed-1", "exchangeRate", Instant.parse("2026-10-16T12:00:00Z"),
                Map.of("fromCurrencyId", "USD"), hex);

        PipelineItem original = itemWithParsed(parsed);
        PipelineItem roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(hex, roundTripped.parsed().eventId());
        assertEquals(original, roundTripped);
    }

    @Test
    void parsedEventIdNullIsRoundTripped() {
        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                "msg-parsed-1", "exchangeRate", Instant.parse("2026-10-16T12:00:00Z"),
                Map.of(), null);

        PipelineItem original = itemWithParsed(parsed);
        PipelineItem roundTripped = mapper.toCore(mapper.toDocument(original));

        assertNull(roundTripped.parsed().eventId());
        assertEquals(original, roundTripped);
    }

    @Test
    void responsesAreRoundTrippedInOrder() {
        String hex1 = new ObjectId().toHexString();
        String hex2 = new ObjectId().toHexString();
        PipelineItem.Response r1 = new PipelineItem.Response(
                "resp-1", Instant.parse("2026-10-16T12:00:00Z"), 1, hex1);
        PipelineItem.Response r2 = new PipelineItem.Response(
                "resp-2", Instant.parse("2026-10-16T12:00:01Z"), 1, hex2);

        PipelineItem original = itemWithResponses(List.of(r1, r2));
        PipelineItem roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(List.of(r1, r2), roundTripped.responses());
        assertEquals(hex1, roundTripped.responses().get(0).eventId());
        assertEquals(hex2, roundTripped.responses().get(1).eventId());
        assertEquals(original, roundTripped);
    }

    @Test
    void emptyResponsesListIsRoundTripped() {
        PipelineItem original = new PipelineItem(
                "file-no-responses.xml",
                "cid-1",
                "exchangeRate",
                new PipelineItem.Parsed(
                        "msg-p", "exchangeRate", Instant.parse("2026-10-16T12:00:00Z"),
                        Map.of(), new ObjectId().toHexString()),
                List.of(),
                0,
                PipelineItemStatus.PARSED,
                Instant.parse("2026-10-16T12:00:00Z"));

        PipelineItem roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(List.of(), roundTripped.responses());
        assertEquals(original, roundTripped);
    }

    @Test
    void parsedDataMapWithMixedValuesIsRoundTripped() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("fromCurrencyId", "USD");
        data.put("toCurrencyId", "MXN");
        data.put("buyRate", 18.52);
        data.put("sellRate", 18.60);
        data.put("regionId", 1);
        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                "msg-p", "exchangeRate", Instant.parse("2026-10-16T12:00:00Z"),
                data, new ObjectId().toHexString());

        PipelineItem original = itemWithParsed(parsed);
        PipelineItem roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(data, roundTripped.parsed().data());
        assertEquals(original, roundTripped);
    }

    private void assertRoundTripForStatus(PipelineItemStatus status) {
        PipelineItem original = sampleItem(status);
        PipelineItem roundTripped = mapper.toCore(mapper.toDocument(original));
        assertEquals(original, roundTripped);
        assertEquals(status, roundTripped.status());
    }

    private PipelineItem sampleItem(PipelineItemStatus status) {
        return new PipelineItem(
                "file-" + status.name() + ".xml",
                "cid-" + status.name(),
                "exchangeRate",
                new PipelineItem.Parsed(
                        "msg-parsed", "exchangeRate", Instant.parse("2026-10-16T12:00:00Z"),
                        Map.of("key", "value"), new ObjectId().toHexString()),
                List.of(new PipelineItem.Response(
                        "msg-resp", Instant.parse("2026-10-16T12:00:01Z"), 1,
                        new ObjectId().toHexString())),
                1,
                status,
                Instant.parse("2026-10-16T12:00:01Z"));
    }

    private PipelineItem itemWithParsed(PipelineItem.Parsed parsed) {
        return new PipelineItem(
                "file-with-parsed.xml",
                "cid-1",
                "exchangeRate",
                parsed,
                List.of(),
                0,
                PipelineItemStatus.PARSED,
                Instant.parse("2026-10-16T12:00:00Z"));
    }

    private PipelineItem itemWithResponses(List<PipelineItem.Response> responses) {
        return new PipelineItem(
                "file-with-responses.xml",
                "cid-r",
                "exchangeRate",
                new PipelineItem.Parsed(
                        "msg-p", "exchangeRate", Instant.parse("2026-10-16T12:00:00Z"),
                        Map.of(), new ObjectId().toHexString()),
                responses,
                responses.size(),
                PipelineItemStatus.ACCEPTED,
                Instant.parse("2026-10-16T12:00:01Z"));
    }
}
