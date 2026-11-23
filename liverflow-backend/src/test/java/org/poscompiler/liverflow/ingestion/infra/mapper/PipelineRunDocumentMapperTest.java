package org.poscompiler.liverflow.ingestion.infra.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.List;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;

/**
 * Pure JUnit 5 unit tests for {@link PipelineRunDocumentMapper}.
 */
class PipelineRunDocumentMapperTest {

    private final PipelineRunDocumentMapper mapper = new PipelineRunDocumentMapper();

    @Test
    void roundTripStatusUploaded() {
        assertRoundTripForStatus(PipelineRunStatus.UPLOADED);
    }

    @Test
    void roundTripStatusDispatched() {
        assertRoundTripForStatus(PipelineRunStatus.DISPATCHED);
    }

    @Test
    void roundTripStatusInProgress() {
        assertRoundTripForStatus(PipelineRunStatus.IN_PROGRESS);
    }

    @Test
    void roundTripStatusCompleted() {
        assertRoundTripForStatus(PipelineRunStatus.COMPLETED);
    }

    @Test
    void roundTripStatusPartial() {
        assertRoundTripForStatus(PipelineRunStatus.PARTIAL);
    }

    @Test
    void roundTripStatusStalled() {
        assertRoundTripForStatus(PipelineRunStatus.STALLED);
    }

    @Test
    void roundTripStatusControlMismatch() {
        assertRoundTripForStatus(PipelineRunStatus.CONTROL_MISMATCH);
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
    void nullableNestedFieldsAreRoundTripped() {
        PipelineRun original = new PipelineRun(
                "cid-minimal",
                null,
                null,
                null,
                null,
                PipelineRunStatus.UPLOADED,
                Instant.parse("2026-10-16T12:00:00Z"),
                null,
                Instant.parse("2026-10-16T12:00:00Z"),
                null);

        PipelineRun roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(original, roundTripped);
        assertEquals(List.of(), roundTripped.chunks());
        assertNull(roundTripped.source());
        assertNull(roundTripped.control());
        assertNull(roundTripped.parserTelemetry());
        assertNull(roundTripped.workerPersistence());
        assertNull(roundTripped.counters());
    }

    @Test
    void sourceWithBothEventIdHexRoundTripsStably() {
        String uploadHex = new ObjectId().toHexString();
        String orchestratorHex = new ObjectId().toHexString();
        PipelineRun.Source source = new PipelineRun.Source(
                "bucket", "obj", "gen", "gcs-msg-1", 42L, "md5x", uploadHex, orchestratorHex);
        PipelineRun original = runWithSource(source);

        PipelineRun roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(uploadHex, roundTripped.source().uploadEventId());
        assertEquals(orchestratorHex, roundTripped.source().orchestratorEventId());
        assertEquals(original, roundTripped);
    }

    @Test
    void sourceWithBigQueryAndControlTelemetryPersistenceRoundTrips() {
        String ctrlEventHex = new ObjectId().toHexString();
        String telemetryEventHex = new ObjectId().toHexString();
        String persistenceEventHex = new ObjectId().toHexString();

        PipelineRun.BigQuerySource bq = new PipelineRun.BigQuerySource(
                "liverpool-prod",
                "mart_pos",
                "vw_prices_delta",
                "bquxjob_123",
                Instant.parse("2026-11-05T17:00:00Z"),
                "updated_at >= '2026-11-05'");
        PipelineRun.Source source = new PipelineRun.Source(
                "BIGQUERY_VIEW",
                "bigquery://liverpool-prod/mart_pos/vw_prices_delta",
                null,
                null,
                null,
                null,
                null,
                null,
                bq,
                null,
                ctrlEventHex);
        PipelineRun.Control control = new PipelineRun.Control(
                "[1000]",
                1000,
                1000,
                true,
                0,
                "DISPATCHED",
                2,
                ctrlEventHex);
        PipelineRun.ParserTelemetry telemetry = new PipelineRun.ParserTelemetry(
                500,
                500,
                498,
                2,
                0,
                1,
                List.of(0),
                List.of(new PipelineRun.ErrorSample(0, 142, "SKU-1", "INVALID_PRICE_FORMAT", "Bad price")),
                List.of(telemetryEventHex));
        PipelineRun.WorkerPersistence persistence = new PipelineRun.WorkerPersistence(
                "prices",
                "priceBatches",
                498,
                50,
                350,
                98,
                0,
                400,
                2,
                1,
                List.of(0),
                List.of(new PipelineRun.PersistedBatch(0, 0, "cid:0:0", "price-batch-0-0.xml", 200)),
                List.of(persistenceEventHex));

        PipelineRun original = new PipelineRun(
                "cid-full",
                "prices",
                source,
                control,
                telemetry,
                persistence,
                List.of(new PipelineRun.Chunk(0, 2, 2, 501, "gs://b/o", "m1")),
                new PipelineRun.Counters(1000, 2, 2, 2, 0),
                PipelineRunStatus.COMPLETED,
                Instant.parse("2026-11-05T17:00:00Z"),
                Instant.parse("2026-11-05T17:00:01Z"),
                Instant.parse("2026-11-05T17:00:05Z"),
                Instant.parse("2026-11-05T17:00:05Z"));

        PipelineRun roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(original, roundTripped);
        assertEquals("BIGQUERY_VIEW", roundTripped.source().type());
        assertEquals(bq, roundTripped.source().bigQuery());
        assertEquals(control, roundTripped.control());
        assertEquals(telemetry, roundTripped.parserTelemetry());
        assertEquals(persistence, roundTripped.workerPersistence());
    }

    @Test
    void sourceWithOneNullEventIdRoundTrips() {
        String orchestratorHex = new ObjectId().toHexString();
        PipelineRun.Source source = new PipelineRun.Source(
                "bucket", "obj", "gen", "gcs-msg-1", 42L, "md5x", null, orchestratorHex);
        PipelineRun original = runWithSource(source);

        PipelineRun roundTripped = mapper.toCore(mapper.toDocument(original));

        assertNull(roundTripped.source().uploadEventId());
        assertEquals(orchestratorHex, roundTripped.source().orchestratorEventId());
        assertEquals(original, roundTripped);
    }

    @Test
    void sourceWithBothEventIdNullRoundTrips() {
        PipelineRun.Source source = new PipelineRun.Source(
                "bucket", "obj", "gen", "gcs-msg-1", 42L, "md5x", null, null);
        PipelineRun original = runWithSource(source);

        PipelineRun roundTripped = mapper.toCore(mapper.toDocument(original));

        assertNull(roundTripped.source().uploadEventId());
        assertNull(roundTripped.source().orchestratorEventId());
        assertEquals(original, roundTripped);
    }

    @Test
    void chunksAreRoundTrippedInOrder() {
        PipelineRun.Chunk c1 = new PipelineRun.Chunk(0, 2, 1, 500, "/tmp/a.xml", "msg-1");
        PipelineRun.Chunk c2 = new PipelineRun.Chunk(1, 2, 501, 1000, "/tmp/b.xml", "msg-2");
        PipelineRun original = new PipelineRun(
                "cid-chunked",
                "exchangeRate",
                null,
                List.of(c1, c2),
                null,
                PipelineRunStatus.DISPATCHED,
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"),
                Instant.parse("2026-10-16T12:00:01Z"),
                null);

        PipelineRun roundTripped = mapper.toCore(mapper.toDocument(original));

        assertEquals(List.of(c1, c2), roundTripped.chunks());
        assertEquals(original, roundTripped);
    }

    @Test
    void countersAreRoundTripped() {
        PipelineRun.Counters counters = new PipelineRun.Counters(10, 7, 7, 6, 3);
        PipelineRun original = new PipelineRun(
                "cid-counters",
                "exchangeRate",
                null,
                List.of(),
                counters,
                PipelineRunStatus.IN_PROGRESS,
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"),
                Instant.parse("2026-10-16T12:00:10Z"),
                null);

        PipelineRun roundTripped = mapper.toCore(mapper.toDocument(original));

        assertNotNull(roundTripped.counters());
        assertEquals(counters, roundTripped.counters());
        assertEquals(3, roundTripped.counters().dlq());
        assertEquals(original, roundTripped);
    }

    private void assertRoundTripForStatus(PipelineRunStatus status) {
        PipelineRun original = sampleRun(status);
        PipelineRun roundTripped = mapper.toCore(mapper.toDocument(original));
        assertEquals(original, roundTripped);
        assertEquals(status, roundTripped.status());
    }

    private PipelineRun sampleRun(PipelineRunStatus status) {
        return new PipelineRun(
                "cid-" + status.name(),
                "exchangeRate",
                new PipelineRun.Source(
                        "bucket", "obj", "gen", "gcs-msg", 100L, "md5",
                        new ObjectId().toHexString(), new ObjectId().toHexString()),
                List.of(new PipelineRun.Chunk(0, 1, 1, 100, "/tmp/f.xml", "msg-f")),
                new PipelineRun.Counters(5, 3, 2, 2),
                status,
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"),
                Instant.parse("2026-10-16T12:00:05Z"),
                status == PipelineRunStatus.COMPLETED
                        || status == PipelineRunStatus.PARTIAL
                        || status == PipelineRunStatus.CONTROL_MISMATCH
                        ? Instant.parse("2026-10-16T12:00:10Z") : null);
    }

    private PipelineRun runWithSource(PipelineRun.Source source) {
        return new PipelineRun(
                "cid-src",
                "exchangeRate",
                source,
                List.of(),
                new PipelineRun.Counters(1, 1, 1, 1),
                PipelineRunStatus.COMPLETED,
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"),
                Instant.parse("2026-10-16T12:00:10Z"),
                Instant.parse("2026-10-16T12:00:10Z"));
    }
}
