package org.poscompiler.liverflow.ingestion.application;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRunCounter;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineEventRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjection;

/**
 * Unit tests that pin down the exact calls to {@link DomainEventPublisherPort} that each
 * branch of {@link IngestEventService}'s apply methods must make. The
 * {@code verify(eventPublisher)} assertions are byte-exact with the pre-Fase-4 version —
 * Fase 4 D10 kept the shape of the tests and only rewrote the setup; Fase 5 D1 kept the
 * same 4 method names ({@code runCreated}, {@code runUpdated}, {@code itemUpdated},
 * {@code externalHealthChanged}) when extracting the eventPublisher into the outbound port
 * — the shape is byte-exact zero-churn.
 *
 * <p>The 4 ports are stubbed with Mockito; {@link PipelineProjection} is pure and used
 * real (mocking it would hide branch-dispatch bugs). End-to-end coverage of the Mongo
 * wire shape lives in {@code PipelineMongoIntegrationTest}.
 */
class IngestEventServiceBroadcastTest {

    private PipelineEventRepositoryPort eventPort;
    private PipelineRunRepositoryPort runPort;
    private PipelineItemRepositoryPort itemPort;
    private DomainEventPublisherPort eventPublisher;
    private IngestEventService service;

    @BeforeEach
    void setUp() {
        eventPort = mock(PipelineEventRepositoryPort.class);
        runPort = mock(PipelineRunRepositoryPort.class);
        itemPort = mock(PipelineItemRepositoryPort.class);
        eventPublisher = mock(DomainEventPublisherPort.class);
        PipelineProjection projection = new PipelineProjection();
        service = new IngestEventService(eventPort, runPort, itemPort, eventPublisher, projection);
    }

    // -- applyGcsUpload -----------------------------------------------------------------

    @Test
    void gcsUploadWithMatchingRunBroadcastsRunUpdated() {
        when(runPort.backfillUploadEventId(any(), any())).thenReturn(Optional.of("cid-match"));

        service.applyGcsUpload(event("gcs-msg-1", PipelineStage.GCS_UPLOAD, null, null));

        verify(eventPublisher).runUpdated("cid-match");
    }

    @Test
    void gcsUploadWithoutMatchingRunDoesNotBroadcast() {
        when(runPort.backfillUploadEventId(any(), any())).thenReturn(Optional.empty());

        service.applyGcsUpload(event("gcs-msg-2", PipelineStage.GCS_UPLOAD, null, null));

        verify(eventPublisher, never()).runUpdated(any());
        verify(eventPublisher, never()).runCreated(any());
        verify(eventPublisher, never()).itemUpdated(any(), any());
    }

    // -- applyOrchestrator --------------------------------------------------------------

    @Test
    void orchestratorInsertBroadcastsRunCreated() {
        when(eventPort.findByStageAndMessageId(any(), any())).thenReturn(Optional.empty());
        when(runPort.upsertFromOrchestrator(any())).thenReturn(true);

        service.applyOrchestrator(orchestratorEvent("cid-new"));

        verify(eventPublisher).runCreated("cid-new");
        verify(eventPublisher, never()).runUpdated(any());
    }

    @Test
    void orchestratorUpdateBroadcastsRunUpdated() {
        when(eventPort.findByStageAndMessageId(any(), any())).thenReturn(Optional.empty());
        when(runPort.upsertFromOrchestrator(any())).thenReturn(false);

        service.applyOrchestrator(orchestratorEvent("cid-existing"));

        verify(eventPublisher).runUpdated("cid-existing");
        verify(eventPublisher, never()).runCreated(any());
    }

    @Test
    void orchestratorWithoutCorrelationIdDoesNotBroadcast() {
        service.applyOrchestrator(event("orch-msg", PipelineStage.ORCHESTRATOR, null, null));

        verify(eventPublisher, never()).runCreated(any());
        verify(eventPublisher, never()).runUpdated(any());
    }

    // -- applyParserOutput --------------------------------------------------------------

    @Test
    void parserOutputBroadcastsItemUpdatedThenRunUpdated() {
        when(itemPort.findById(any())).thenReturn(Optional.empty());

        service.applyParserOutput(parserEvent("file-1.xml", "cid-1"));

        verify(eventPublisher).itemUpdated("file-1.xml", "cid-1");
        verify(eventPublisher).runUpdated("cid-1");
        verify(eventPublisher, never()).runCreated(any());
    }

    @Test
    void parserOutputWithoutCorrelationIdOnlyBroadcastsItem() {
        when(itemPort.findById(any())).thenReturn(Optional.empty());

        service.applyParserOutput(parserEvent("file-2.xml", null));

        verify(eventPublisher).itemUpdated("file-2.xml", null);
        verify(eventPublisher, never()).runUpdated(any());
    }

    @Test
    void parserOutputPropagatesMongoFailureAndSkipsBroadcast() {
        when(itemPort.findById(any())).thenReturn(Optional.empty());
        org.mockito.Mockito.doThrow(new RuntimeException("boom"))
                .when(itemPort).upsertFromParserOutput(any());

        try {
            service.applyParserOutput(parserEvent("file-fail.xml", "cid-fail"));
            org.junit.jupiter.api.Assertions.fail("expected exception");
        } catch (RuntimeException expected) {
            // ok
        }
        verify(eventPublisher, never()).itemUpdated(any(), any());
        verify(eventPublisher, never()).runUpdated(any());
    }

    // -- applyMessagingResponse ---------------------------------------------------------

    @Test
    void messagingResponseFirstTimeBroadcastsItemAndRunUpdated() {
        when(itemPort.appendResponseIfAbsent(any())).thenReturn(true);
        // Service does findById after the push (readback for status transition).
        PipelineItem item = new PipelineItem(
                "file-r1.xml", "cid-r1", "exchangeRate",
                new PipelineItem.Parsed("msg-p", "exchangeRate",
                        Instant.parse("2026-10-16T12:00:00Z"), Map.of(), null),
                List.of(), 1, PipelineItemStatus.PARSED,
                Instant.parse("2026-10-16T12:00:01Z"));
        when(itemPort.findById("file-r1.xml")).thenReturn(Optional.of(item));

        service.applyMessagingResponse(responseEvent("file-r1.xml", "cid-r1", "[{\"acceptedCount\":1}]"));

        verify(eventPublisher).itemUpdated("file-r1.xml", "cid-r1");
        verify(eventPublisher).runUpdated("cid-r1");
    }

    @Test
    void messagingResponseReentryIsNoBroadcast() {
        // Pub/Sub re-delivery: dedupQuery misses the existing doc because the response
        // messageId is already in responses[]. Port returns false ⇒ no broadcasts.
        when(itemPort.appendResponseIfAbsent(any())).thenReturn(false);
        when(itemPort.findById(any())).thenReturn(Optional.empty());

        service.applyMessagingResponse(responseEvent("file-dup.xml", "cid-dup", "[{\"acceptedCount\":1}]"));

        verify(eventPublisher, never()).itemUpdated(any(), any());
        verify(eventPublisher, never()).runUpdated(any());
    }

    // -- applyDlq -----------------------------------------------------------------------

    @Test
    void dlqWithCorrelationIdIncrementsCounterAndBroadcastsRunUpdated() {
        Instant publishTime = Instant.parse("2026-10-15T14:52:00Z");
        when(eventPort.append(any())).thenAnswer(inv -> inv.getArgument(0));

        IncomingMessage msg = new IncomingMessage(
                "dlq-msg-1",
                publishTime,
                "{\"correlationId\":\"cid-dlq-json\",\"entity\":\"prices\"}".getBytes(StandardCharsets.UTF_8),
                Map.of("CloudPubSubDeadLetterSourceDeliveryCount", "5"));

        service.ingest(msg, "orchestrator-prices-dlq", PipelineStage.DLQ);

        verify(runPort).incrementCounter(
                eq("cid-dlq-json"),
                eq(PipelineRunCounter.DLQ),
                eq(1),
                eq(publishTime),
                eq("prices"));
        verify(eventPublisher).runUpdated("cid-dlq-json");
    }

    @Test
    void dlqWithoutCorrelationIdDoesNotBroadcast() {
        service.applyDlq(event("dlq-msg-no-cid", PipelineStage.DLQ, null, null));

        verify(runPort, never()).incrementCounter(any(), any(), org.mockito.ArgumentMatchers.anyInt(), any(), any());
        verify(eventPublisher, never()).runUpdated(any());
    }

    // -- applyOrchestratorControl / applyParserTelemetry / applyWorkerPersistence -------

    @Test
    void orchestratorControlInsertExtractsJsonPayloadAndBroadcastsRunCreated() {
        Instant publishTime = Instant.parse("2026-10-15T14:52:00Z");
        when(eventPort.append(any())).thenAnswer(inv -> {
            PipelineEvent e = inv.getArgument(0);
            return new PipelineEvent(
                    new ObjectId().toHexString(),
                    e.listener(), e.stage(), e.messageId(),
                    e.correlationId(), e.fileName(), e.moduleName(),
                    e.attributes(), e.payloadRaw(), e.publishTime(), e.receivedAt());
        });
        when(runPort.upsertFromOrchestratorControl(any())).thenReturn(true);

        String json = "{\"correlationId\":\"cid-ctrl-1\",\"entity\":\"prices\",\"totalChunkCount\":2,"
                + "\"source\":{\"type\":\"SAP_GCS_FILE\",\"uri\":\"gs://bkt/prices/p.dat\",\"bucket\":\"bkt\",\"objectId\":\"prices/p.dat\"},"
                + "\"control\":{\"headerRaw\":\"[1000]\",\"expectedRecords\":1000,\"physicalRecords\":995,\"matches\":false,\"discrepancy\":-5,\"status\":\"ABORTED_CONTROL_MISMATCH\"}}";
        IncomingMessage msg = new IncomingMessage(
                "ctrl-msg-1", publishTime, json.getBytes(StandardCharsets.UTF_8), Map.of());

        service.ingest(msg, "orchestrator-control", PipelineStage.ORCHESTRATOR_CONTROL);

        verify(runPort).upsertFromOrchestratorControl(any());
        verify(eventPublisher).runCreated("cid-ctrl-1");
    }

    @Test
    void parserTelemetryUpdatesRunAndBroadcastsRunUpdated() {
        Instant publishTime = Instant.parse("2026-10-15T14:52:05Z");
        when(eventPort.append(any())).thenAnswer(inv -> {
            PipelineEvent e = inv.getArgument(0);
            return new PipelineEvent(
                    new ObjectId().toHexString(),
                    e.listener(), e.stage(), e.messageId(),
                    e.correlationId(), e.fileName(), e.moduleName(),
                    e.attributes(), e.payloadRaw(), e.publishTime(), e.receivedAt());
        });
        when(runPort.findById("cid-tel-1")).thenReturn(Optional.empty());

        String json = "{\"correlationId\":\"cid-tel-1\",\"entity\":\"prices\",\"chunkIndex\":0,\"totalChunkCount\":1,"
                + "\"telemetry\":{\"expectedChunkRecords\":500,\"recordsRead\":500,\"recordsValidFormat\":499,\"recordsInvalidFormat\":1,\"recordsFilteredOut\":0},"
                + "\"errorsSample\":[{\"lineNumber\":12,\"errorCode\":\"INVALID_DECIMAL\",\"rawExcerpt\":\"X\"}]}";
        IncomingMessage msg = new IncomingMessage(
                "tel-msg-1", publishTime, json.getBytes(StandardCharsets.UTF_8), Map.of());

        service.ingest(msg, "worker-parser-telemetry", PipelineStage.PARSER_TELEMETRY);

        verify(runPort).updateFromParserTelemetry(any());
        verify(eventPublisher).runUpdated("cid-tel-1");
    }

    @Test
    void workerPersistenceUpdatesRunAndBroadcastsRunUpdated() {
        Instant publishTime = Instant.parse("2026-10-15T14:52:10Z");
        when(eventPort.append(any())).thenAnswer(inv -> {
            PipelineEvent e = inv.getArgument(0);
            return new PipelineEvent(
                    new ObjectId().toHexString(),
                    e.listener(), e.stage(), e.messageId(),
                    e.correlationId(), e.fileName(), e.moduleName(),
                    e.attributes(), e.payloadRaw(), e.publishTime(), e.receivedAt());
        });
        when(runPort.findById("cid-wp-1")).thenReturn(Optional.empty());

        String json = "{\"correlationId\":\"cid-wp-1\",\"entity\":\"prices\",\"chunkIndex\":0,\"totalChunkCount\":1,"
                + "\"statePersistence\":{\"collection\":\"prices\",\"recordsEvaluated\":500,\"recordsInserted\":0,\"recordsUpdated\":0,\"recordsUnchanged\":500,\"recordsDbError\":0},"
                + "\"batchPersistence\":{\"collection\":\"priceBatches\",\"recordsToEmit\":0,\"batchesSaved\":0,\"batches\":[]}}";
        IncomingMessage msg = new IncomingMessage(
                "wp-msg-1", publishTime, json.getBytes(StandardCharsets.UTF_8), Map.of());

        service.ingest(msg, "worker-persistence", PipelineStage.WORKER_PERSISTENCE);

        verify(runPort).updateFromWorkerPersistence(any());
        verify(eventPublisher).runUpdated("cid-wp-1");
    }

    // -- helpers ------------------------------------------------------------------------

    private static PipelineEvent event(String messageId, PipelineStage stage,
                                       String correlationId, String fileName) {
        return new PipelineEvent(
                new ObjectId().toHexString(),
                listenerFor(stage),
                stage,
                messageId,
                correlationId,
                fileName,
                null,
                Map.of(),
                null,
                Instant.parse("2026-10-15T14:52:00Z"),
                Instant.parse("2026-10-15T14:52:01Z"));
    }

    private static PipelineEvent orchestratorEvent(String correlationId) {
        Map<String, String> attrs = new HashMap<>();
        attrs.put("x-source-bucket", "test-bucket");
        attrs.put("x-source-object-id", "exrates/abc.dat");
        attrs.put("x-source-generation", "1");
        attrs.put("x-gcs-message-id", "gcs-msg");
        return new PipelineEvent(
                new ObjectId().toHexString(),
                "orchestrator-exrates",
                PipelineStage.ORCHESTRATOR,
                "orch-" + correlationId,
                correlationId,
                null,
                null,
                attrs,
                "{}",
                Instant.parse("2026-10-15T14:52:00Z"),
                Instant.parse("2026-10-15T14:52:01Z"));
    }

    private static PipelineEvent parserEvent(String fileName, String correlationId) {
        return new PipelineEvent(
                new ObjectId().toHexString(),
                "worker-messaging-request",
                PipelineStage.WORKER_MESSAGING_REQUEST,
                "req-" + fileName,
                correlationId,
                fileName,
                "exrates",
                Map.of(),
                "<exchangeRate><fromCurrencyId>USD</fromCurrencyId></exchangeRate>",
                Instant.parse("2026-10-15T14:52:00Z"),
                Instant.parse("2026-10-15T14:52:01Z"));
    }

    private static PipelineEvent responseEvent(String fileName, String correlationId, String payload) {
        return new PipelineEvent(
                new ObjectId().toHexString(),
                "worker-messaging-response",
                PipelineStage.WORKER_MESSAGING_RESPONSE,
                "resp-" + fileName,
                correlationId,
                fileName,
                null,
                Map.of(),
                payload,
                Instant.parse("2026-10-15T14:52:00Z"),
                Instant.parse("2026-10-15T14:52:01Z"));
    }

    private static String listenerFor(PipelineStage stage) {
        return switch (stage) {
            case GCS_UPLOAD -> "gcs-upload";
            case ORCHESTRATOR_CONTROL -> "orchestrator-control";
            case ORCHESTRATOR -> "orchestrator-exrates";
            case PARSER_TELEMETRY -> "worker-parser-telemetry";
            case WORKER_PERSISTENCE -> "worker-persistence";
            case WORKER_MESSAGING_REQUEST -> "worker-messaging-request";
            case WORKER_MESSAGING_RESPONSE -> "worker-messaging-response";
            case DLQ -> "orchestrator-prices-dlq";
        };
    }
}
