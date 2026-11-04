package org.poscompiler.liverflow.ingestion.infra.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;

/**
 * Pure JUnit 5 unit tests for {@link PipelineEventDocumentMapper} — no Spring, no Mockito.
 * The suite exercises:
 * <ul>
 *   <li>Round-trip equality for each of the 5 stages (records have structural equals).</li>
 *   <li>Null handling: {@code toCore(null)} / {@code toDocument(null)} both return {@code null}.</li>
 *   <li>{@code attributes} map empty vs. populated.</li>
 *   <li>{@code ObjectId id} ↔ hex {@code String id} round-trip, including the {@code id=null}
 *       case used by the writer before insert.</li>
 * </ul>
 */
class PipelineEventDocumentMapperTest {

    private final PipelineEventDocumentMapper mapper = new PipelineEventDocumentMapper();

    @Test
    void roundTripGcsUpload() {
        PipelineEvent original = sampleEvent(PipelineStage.GCS_UPLOAD, new ObjectId().toHexString());
        PipelineEvent roundTripped = mapper.toCore(mapper.toDocument(original));
        assertEquals(original, roundTripped);
    }

    @Test
    void roundTripOrchestrator() {
        PipelineEvent original = sampleEvent(PipelineStage.ORCHESTRATOR, new ObjectId().toHexString());
        PipelineEvent roundTripped = mapper.toCore(mapper.toDocument(original));
        assertEquals(original, roundTripped);
    }

    @Test
    void roundTripWorkerMessagingRequest() {
        PipelineEvent original = sampleEvent(PipelineStage.WORKER_MESSAGING_REQUEST,
                new ObjectId().toHexString());
        PipelineEvent roundTripped = mapper.toCore(mapper.toDocument(original));
        assertEquals(original, roundTripped);
    }

    @Test
    void roundTripWorkerMessagingResponse() {
        PipelineEvent original = sampleEvent(PipelineStage.WORKER_MESSAGING_RESPONSE,
                new ObjectId().toHexString());
        PipelineEvent roundTripped = mapper.toCore(mapper.toDocument(original));
        assertEquals(original, roundTripped);
    }

    @Test
    void roundTripDlqWithRepublishMetadata() {
        PipelineEvent original = new PipelineEvent(
                new ObjectId().toHexString(),
                "orchestrator-prices-dlq",
                PipelineStage.DLQ,
                "msg-dlq-1",
                "cid-dlq-1",
                null,
                "prices",
                Map.of("CloudPubSubDeadLetterSourceDeliveryCount", "5"),
                "{\"correlationId\":\"cid-dlq-1\",\"entity\":\"prices\"}",
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"),
                Instant.parse("2026-10-16T12:05:00Z"),
                "repub-msg-99",
                2);
        PipelineEvent roundTripped = mapper.toCore(mapper.toDocument(original));
        assertEquals(original, roundTripped);
        assertEquals(Instant.parse("2026-10-16T12:05:00Z"), roundTripped.republishedAt());
        assertEquals("repub-msg-99", roundTripped.republishedMessageId());
        assertEquals(2, roundTripped.republishCount());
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
    void nullableFieldsAreRoundTripped() {
        PipelineEvent original = new PipelineEvent(
                null,                           // id null (pre-insert)
                "gcs-upload",
                PipelineStage.GCS_UPLOAD,
                "msg-1",
                null,                           // correlationId null (GCS upload has no cid in attrs)
                null,                           // fileName null
                null,                           // moduleName null
                Map.of(),                       // attributes empty
                "{\"x\":1}",
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"));

        PipelineEvent roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(original, roundTripped);
        assertNull(roundTripped.id());
        assertNull(roundTripped.correlationId());
        assertNull(roundTripped.fileName());
        assertNull(roundTripped.moduleName());
    }

    @Test
    void populatedAttributesAreRoundTripped() {
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("x-correlation-id", "cid-123");
        attrs.put("x-file-name", "exchangeRate-abc.xml");
        attrs.put("x-module-name", "exchangeRate");

        PipelineEvent original = new PipelineEvent(
                new ObjectId().toHexString(),
                "worker-messaging-request",
                PipelineStage.WORKER_MESSAGING_REQUEST,
                "msg-xml-1",
                "cid-123",
                "exchangeRate-abc.xml",
                "exchangeRate",
                attrs,
                "<xml/>",
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"));

        PipelineEvent roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(original, roundTripped);
        assertEquals(attrs, roundTripped.attributes());
    }

    @Test
    void objectIdHexRoundTripIsStable() {
        String hex = new ObjectId().toHexString();
        PipelineEvent original = sampleEvent(PipelineStage.GCS_UPLOAD, hex);

        var doc = mapper.toDocument(original);
        assertEquals(hex, doc.getId().toHexString());

        PipelineEvent back = mapper.toCore(doc);
        assertEquals(hex, back.id());
    }

    private PipelineEvent sampleEvent(PipelineStage stage, String id) {
        return new PipelineEvent(
                id,
                "listener-" + stage.name().toLowerCase().replace('_', '-'),
                stage,
                "msg-" + stage.name(),
                "cid-sample",
                "file-sample.xml",
                "exchangeRate",
                Map.of("key", "value"),
                "{}",
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"));
    }
}
