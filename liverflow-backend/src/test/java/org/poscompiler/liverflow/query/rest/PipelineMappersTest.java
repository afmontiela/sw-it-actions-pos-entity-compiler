package org.poscompiler.liverflow.query.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.query.rest.dto.PipelineEventResponse;
import org.poscompiler.liverflow.query.rest.dto.PipelineItemResponse;
import org.poscompiler.liverflow.query.rest.dto.PipelineRunResponse;
import org.poscompiler.liverflow.query.rest.mapper.PipelineEventMapper;
import org.poscompiler.liverflow.query.rest.mapper.PipelineItemMapper;
import org.poscompiler.liverflow.query.rest.mapper.PipelineRunMapper;

/**
 * Pure unit coverage of the three static mappers. No Spring context — mappers are
 * side-effect-free pure functions; a {@code @SpringBootTest} would be overkill.
 *
 * <p>Fase 6: inputs are now core {@code record}s (not the legacy {@code persistence.model.*}
 * {@code @Document} classes); DTO shape is preserved byte-exact.
 */
class PipelineMappersTest {

    @Test
    void mapsFullPipelineRun() {
        PipelineRun.Source source = new PipelineRun.Source(
                "my-bucket", "exrates/tdc.dat.txt", "1", "gcs-msg-1",
                1024L, "abc123", /* uploadEventId */ null, /* orchestratorEventId */ null);
        PipelineRun.Chunk chunk = new PipelineRun.Chunk(
                0, 1, 1, 5, "gs://my-bucket/exrates/tdc.dat.txt", "orch-msg-1");
        PipelineRun.Counters counters = new PipelineRun.Counters(5, 5, 5, 5, 2);

        PipelineRun run = new PipelineRun(
                "cid-123",
                "exrates",
                source,
                List.of(chunk),
                counters,
                PipelineRunStatus.COMPLETED,
                Instant.parse("2026-10-13T10:00:00Z"),
                Instant.parse("2026-10-13T10:00:10Z"),
                Instant.parse("2026-10-13T10:05:00Z"),
                Instant.parse("2026-10-13T10:05:00Z"));

        PipelineRunResponse response = PipelineRunMapper.toResponse(run);

        assertEquals("cid-123", response.correlationId());
        assertEquals("exrates", response.entity());
        assertEquals("COMPLETED", response.status());
        assertEquals(Instant.parse("2026-10-13T10:05:00Z"), response.lastEventAt());
        assertNotNull(response.source());
        assertEquals("my-bucket", response.source().bucket());
        assertEquals(1024L, response.source().size());
        assertEquals(1, response.chunks().size());
        assertEquals(5, response.counters().accepted());
        assertEquals(2, response.counters().dlq());
    }

    @Test
    void mapsPipelineRunWithControlParserTelemetryAndWorkerPersistence() {
        String ctrlHex = new ObjectId().toHexString();
        String telHex = new ObjectId().toHexString();
        String wpHex = new ObjectId().toHexString();
        PipelineRun.BigQuerySource bq = new PipelineRun.BigQuerySource(
                "crp-dev-proj", "pos_ds", "vw_employees_delta", "job-1",
                Instant.parse("2026-10-13T10:00:00Z"), "delta");
        PipelineRun.Source source = new PipelineRun.Source(
                "BIGQUERY_VIEW", "bq://crp-dev-proj.pos_ds.vw_employees_delta",
                null, null, null, null, null, null, bq, null, ctrlHex);
        PipelineRun.Control control = new PipelineRun.Control(
                null, 850, 850, true, 0, "DISPATCHED", 1, ctrlHex);
        PipelineRun.ParserTelemetry pt = new PipelineRun.ParserTelemetry(
                850, 850, 849, 1, 0, 1, List.of(0),
                List.of(new PipelineRun.ErrorSample(0, 10, "emp=1", "INVALID_EMAIL", "bad")),
                List.of(telHex));
        PipelineRun.WorkerPersistence wp = new PipelineRun.WorkerPersistence(
                "employees", "employeeBatches", 849, 100, 50, 699, 0, 150, 2, 1,
                List.of(0),
                List.of(new PipelineRun.PersistedBatch(0, 0, "b-0", "emp-0-0.xml", 100)),
                List.of(wpHex));

        PipelineRun run = new PipelineRun(
                "cid-stage-telemetry",
                "employee",
                source,
                control,
                pt,
                wp,
                List.of(),
                new PipelineRun.Counters(850, 2, 2, 150, 0),
                PipelineRunStatus.PARTIAL,
                Instant.parse("2026-10-13T10:00:00Z"),
                Instant.parse("2026-10-13T10:00:01Z"),
                Instant.parse("2026-10-13T10:01:00Z"),
                Instant.parse("2026-10-13T10:01:00Z"));

        PipelineRunResponse response = PipelineRunMapper.toResponse(run);

        assertEquals("BIGQUERY_VIEW", response.source().type());
        assertEquals("vw_employees_delta", response.source().bigQuery().viewName());
        assertEquals(850, response.control().expectedRecords());
        assertEquals(ctrlHex, response.control().eventId());
        assertEquals(849, response.parserTelemetry().recordsValidFormat());
        assertEquals(1, response.parserTelemetry().errorsSample().size());
        assertEquals(699, response.workerPersistence().recordsUnchanged());
        assertEquals(2, response.workerPersistence().batchesSaved());
        assertEquals(1, response.workerPersistence().batches().size());
    }

    @Test
    void mapsPipelineRunWithNullSourceAndEmptyChunks() {
        PipelineRun run = new PipelineRun(
                "cid-empty",
                /* entity */ null,
                /* source */ null,
                /* chunks (null → List.of() by compact constructor) */ null,
                /* counters */ null,
                /* status */ null,
                /* uploadedAt */ null,
                /* dispatchedAt */ null,
                /* lastEventAt */ null,
                /* completedAt */ null);

        PipelineRunResponse response = PipelineRunMapper.toResponse(run);

        assertEquals("cid-empty", response.correlationId());
        assertNull(response.source());
        assertTrue(response.chunks().isEmpty());
        assertNotNull(response.counters());
        assertEquals(0, response.counters().dlq());
    }

    @Test
    void mapsFullPipelineItem() {
        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                "parse-msg-1",
                "exrates",
                Instant.parse("2026-10-13T10:04:00Z"),
                Map.of("fromCurrencyId", "USD", "toCurrencyId", "MXN"),
                /* eventId */ null);
        PipelineItem.Response resp = new PipelineItem.Response(
                "resp-msg-1",
                Instant.parse("2026-10-13T10:04:30Z"),
                1,
                /* eventId */ null);

        PipelineItem item = new PipelineItem(
                "exchangeRate-abc.xml",
                "cid-1",
                "exrates",
                parsed,
                List.of(resp),
                1,
                PipelineItemStatus.ACCEPTED,
                Instant.parse("2026-10-13T10:05:00Z"));

        PipelineItemResponse response = PipelineItemMapper.toResponse(item);

        assertEquals("exchangeRate-abc.xml", response.fileName());
        assertEquals("ACCEPTED", response.status());
        assertEquals(1, response.responses().size());
        assertEquals("USD", response.parsed().data().get("fromCurrencyId"));
    }

    @Test
    void mapsFullPipelineEventWithHexId() {
        String hex = new ObjectId().toHexString();
        PipelineEvent event = new PipelineEvent(
                hex,
                "orchestrator-prices-dlq",
                PipelineStage.DLQ,
                "dlq-msg-1",
                "cid-dlq",
                /* fileName */ null,
                /* moduleName */ null,
                Map.of("CloudPubSubDeadLetterSourceDeliveryCount", "5"),
                "{\"bucket\":\"b\"}",
                Instant.parse("2026-10-13T10:00:00Z"),
                Instant.parse("2026-10-13T10:00:00.100Z"),
                Instant.parse("2026-10-13T10:05:00Z"),
                "repub-msg-99",
                1);

        PipelineEventResponse response = PipelineEventMapper.toResponse(event);

        assertEquals(hex, response.id());
        assertEquals(24, response.id().length());
        assertEquals("DLQ", response.stage());
        assertEquals("orchestrator-prices-dlq", response.listener());
        assertEquals("{\"bucket\":\"b\"}", response.payloadRaw());
        assertEquals(Instant.parse("2026-10-13T10:05:00Z"), response.republishedAt());
        assertEquals("repub-msg-99", response.republishedMessageId());
        assertEquals(1, response.republishCount());
    }

    @Test
    void mapsPipelineEventWithHexFallbackPayload() {
        String hex = new ObjectId().toHexString();
        PipelineEvent event = new PipelineEvent(
                hex,
                "worker-messaging-request",
                PipelineStage.WORKER_MESSAGING_REQUEST,
                "m-1",
                /* correlationId */ null,
                /* fileName */ null,
                /* moduleName */ null,
                /* attributes */ Map.of(),
                "0xdeadbeef",
                /* publishTime */ null,
                /* receivedAt */ null);

        PipelineEventResponse response = PipelineEventMapper.toResponse(event);

        assertEquals("0xdeadbeef", response.payloadRaw(),
                "Hex-fallback payloads must round-trip unchanged");
    }
}
