package org.poscompiler.liverflow.ingestion.core.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.ParsedXmlData;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.model.ResponseAck;
import org.poscompiler.liverflow.shared.core.model.UploadInfo;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.DlqResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.GcsUploadResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.MessagingResponseResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.NoOpResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.OrchestratorResult;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult.ParserOutputResult;

/**
 * Pure-function tests of the {@link PipelineProjection} rules. No Spring context, no
 * Mongo, no broadcaster — just records in / records out. Validates the invariant of Fase 2
 * (the projection is a deterministic pure function of its inputs). Complements
 * {@code persistence.PipelineRunServiceBroadcastTest} (broadcaster contract) and
 * {@code persistence.PipelineMongoIntegrationTest} (end-to-end Mongo scenarios).
 */
class PipelineProjectionTest {

    private final PipelineProjection projection = new PipelineProjection();

    private static final Instant NOW = Instant.parse("2026-10-16T12:00:00Z");

    // -- projectGcsUpload ---------------------------------------------------------------

    @Test
    void gcsUploadReturnsGcsUploadResultWithEventIdAndMessageId() {
        PipelineEvent event = coreEvent("hex-upload-1", "gcs-msg-1",
                PipelineStage.GCS_UPLOAD, null, null);

        PipelineProjectionResult result = projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(result).isInstanceOf(GcsUploadResult.class);
        GcsUploadResult g = (GcsUploadResult) result;
        assertThat(g.gcsMessageId()).isEqualTo("gcs-msg-1");
        assertThat(g.uploadEventId()).isEqualTo("hex-upload-1");
    }

    @Test
    void gcsUploadWithNullEventIdThrows() {
        PipelineEvent event = coreEvent(null, "gcs-msg-nil",
                PipelineStage.GCS_UPLOAD, null, null);

        assertThatThrownBy(() -> projection.project(event, PipelineProjectionContext.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("gcs-msg-nil");
    }

    // -- projectOrchestrator ------------------------------------------------------------

    @Test
    void orchestratorWithoutCorrelationIdReturnsNoOp() {
        PipelineEvent event = coreEvent("hex-orch-1", "orch-1",
                PipelineStage.ORCHESTRATOR, null, null, Map.of());

        PipelineProjectionResult result = projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(result).isInstanceOf(NoOpResult.class);
        assertThat(((NoOpResult) result).reason()).contains("correlationId");
    }

    @Test
    void orchestratorHappyPathReturnsOrchestratorResultWithExpectedItemsFromChunk() {
        PipelineEvent event = coreEvent("hex-orch-2", "orch-2",
                PipelineStage.ORCHESTRATOR, "cid-2", null,
                Map.of("x-source-bucket", "bk", "x-source-object-id", "exrates/f.dat"));
        PipelineRun.Chunk chunk = new PipelineRun.Chunk(0, 1, 1, 5, "exrates/f.dat", "chunk-m");
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(chunk));

        OrchestratorResult o = (OrchestratorResult) projection.project(event, ctx);

        assertThat(o.correlationId()).isEqualTo("cid-2");
        assertThat(o.entity()).isEqualTo("exrates");
        assertThat(o.expectedItemsInc()).isEqualTo(5);
        assertThat(o.nextStatus()).isEqualTo(PipelineRunStatus.DISPATCHED);
        assertThat(o.chunk()).isSameAs(chunk);
    }

    @Test
    void orchestratorWithoutChunkYieldsZeroExpectedItemsInc() {
        PipelineEvent event = coreEvent("hex-orch-3", "orch-3",
                PipelineStage.ORCHESTRATOR, "cid-3", null, Map.of());

        OrchestratorResult o = (OrchestratorResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(o.expectedItemsInc()).isEqualTo(0);
        assertThat(o.chunk()).isNull();
    }

    @Test
    void orchestratorWithoutUploadInfoLeavesSourceSizeAndMd5Null() {
        PipelineEvent event = coreEvent("hex-orch-4", "orch-4",
                PipelineStage.ORCHESTRATOR, "cid-4", null,
                Map.of("x-source-bucket", "bk", "x-source-object-id", "exrates/f.dat",
                        "x-gcs-message-id", "gcs-missing"));

        OrchestratorResult o = (OrchestratorResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(o.source().size()).isNull();
        assertThat(o.source().md5Hash()).isNull();
        assertThat(o.source().uploadEventId()).isNull();
        // uploadedAt falls back to event.publishTime when upload is missing.
        assertThat(o.uploadedAt()).isEqualTo(event.publishTime());
    }

    @Test
    void orchestratorWithUploadInfoPopulatesSourceSizeMd5AndUploadEventId() {
        PipelineEvent event = coreEvent("hex-orch-5", "orch-5",
                PipelineStage.ORCHESTRATOR, "cid-5", null,
                Map.of("x-source-bucket", "bk", "x-source-object-id", "exrates/f.dat",
                        "x-gcs-message-id", "gcs-present"));
        Instant uploadTime = Instant.parse("2026-10-16T11:50:00Z");
        UploadInfo info = new UploadInfo("hex-upload-x", uploadTime, 42L, "md5-xyz");
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.of(info), Optional.empty(),
                Optional.empty(), Optional.empty());

        OrchestratorResult o = (OrchestratorResult) projection.project(event, ctx);

        assertThat(o.source().size()).isEqualTo(42L);
        assertThat(o.source().md5Hash()).isEqualTo("md5-xyz");
        assertThat(o.source().uploadEventId()).isEqualTo("hex-upload-x");
        assertThat(o.source().orchestratorEventId()).isEqualTo("hex-orch-5");
        // uploadedAt comes from upload.publishTime (pre-refactor contract).
        assertThat(o.uploadedAt()).isEqualTo(uploadTime);
    }

    @Test
    void orchestratorEntityInferredFromObjectIdWithSlashSeparator() {
        PipelineEvent event = coreEvent("hex-orch-6", "orch-6",
                PipelineStage.ORCHESTRATOR, "cid-6", null,
                Map.of("x-source-object-id", "exrates/sub/file.dat"));

        OrchestratorResult o = (OrchestratorResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(o.entity()).isEqualTo("exrates");
    }

    @Test
    void orchestratorEntityIsObjectIdWhenNoSlash() {
        PipelineEvent event = coreEvent("hex-orch-7", "orch-7",
                PipelineStage.ORCHESTRATOR, "cid-7", null,
                Map.of("x-source-object-id", "singlefile.dat"));

        OrchestratorResult o = (OrchestratorResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(o.entity()).isEqualTo("singlefile.dat");
    }

    @Test
    void orchestratorMultiChunkAccumulatesNewChunkAndPreservesInProgressStatus() {
        PipelineEvent event = new PipelineEvent(
                "hex-orch-c1",
                "orchestrator-prices",
                PipelineStage.ORCHESTRATOR,
                "orch-msg-c1",
                "cid-prices-multi",
                null,
                "prices",
                Map.of("x-source-bucket", "bk", "x-source-object-id", "prices/precios.dat"),
                null,
                NOW,
                NOW);
        PipelineRun.Chunk chunk0 = new PipelineRun.Chunk(0, 2, 1, 500, "prices/precios.dat", "orch-msg-c0");
        PipelineRun.Chunk chunk1 = new PipelineRun.Chunk(1, 2, 501, 1000, "prices/precios.dat", "orch-msg-c1");
        PipelineRun existingInProgress = new PipelineRun(
                "cid-prices-multi", "prices", null, List.of(chunk0),
                new PipelineRun.Counters(500, 2, 0, 0),
                PipelineRunStatus.IN_PROGRESS, NOW, NOW, NOW, null);

        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(chunk1), Optional.of(existingInProgress));

        OrchestratorResult o = (OrchestratorResult) projection.project(event, ctx);

        assertThat(o.entity()).isEqualTo("prices");
        assertThat(o.expectedItemsInc()).isEqualTo(500);
        assertThat(o.nextStatus()).isEqualTo(PipelineRunStatus.IN_PROGRESS);
        assertThat(o.chunk()).isSameAs(chunk1);
    }

    @Test
    void orchestratorDuplicateChunkDoesNotDoubleIncrementExpectedItems() {
        PipelineEvent event = coreEvent("hex-orch-dup", "orch-msg-c0",
                PipelineStage.ORCHESTRATOR, "cid-prices-dup", null,
                Map.of("x-source-object-id", "prices/precios.dat"));
        PipelineRun.Chunk chunk0 = new PipelineRun.Chunk(0, 2, 1, 500, "prices/precios.dat", "orch-msg-c0");
        PipelineRun existing = new PipelineRun(
                "cid-prices-dup", "prices", null, List.of(chunk0),
                new PipelineRun.Counters(500, 0, 0, 0),
                PipelineRunStatus.DISPATCHED, NOW, NOW, NOW, null);

        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(chunk0), Optional.of(existing));

        OrchestratorResult o = (OrchestratorResult) projection.project(event, ctx);

        assertThat(o.expectedItemsInc()).isEqualTo(0);
    }

    @Test
    void orchestratorWithEmptyAttributesParsesGsFilePathFromChunkAndUploadInfo() {
        PipelineEvent event = new PipelineEvent(
                "hex-orch-prices-gs",
                "orchestrator-prices",
                PipelineStage.ORCHESTRATOR,
                "22192992583147935",
                "bc631bfe-eaad-47da-91da-0143a1b32c5d",
                null,
                null,
                Map.of(),
                null,
                NOW,
                NOW);
        PipelineRun.Chunk chunk = new PipelineRun.Chunk(
                0, 1, 1, 5,
                "gs://crp-dev-sis-posbcs-bkt01/prices/precios_skus_test_11campos_v2_delta.dat",
                "22192992583147935");
        UploadInfo uploadInfo = new UploadInfo(
                "hex-gcs-1", NOW, 288L, "dCpn3A3FMZRtxYSY0YmlDw==",
                "22196285281084395", "1793645144157221");
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.of(uploadInfo), Optional.empty(),
                Optional.empty(), Optional.of(chunk), Optional.empty());

        OrchestratorResult o = (OrchestratorResult) projection.project(event, ctx);

        assertThat(o.entity()).isEqualTo("prices");
        assertThat(o.expectedItemsInc()).isEqualTo(5);
        assertThat(o.source().bucket()).isEqualTo("crp-dev-sis-posbcs-bkt01");
        assertThat(o.source().objectId()).isEqualTo("prices/precios_skus_test_11campos_v2_delta.dat");
        assertThat(o.source().gcsMessageId()).isEqualTo("22196285281084395");
        assertThat(o.source().generation()).isEqualTo("1793645144157221");
        assertThat(o.source().size()).isEqualTo(288L);
    }

    // -- projectParserOutput ------------------------------------------------------------

    @Test
    void parserOutputWithoutFileNameReturnsNoOp() {
        PipelineEvent event = coreEvent("hex-par-1", "par-1",
                PipelineStage.WORKER_MESSAGING_REQUEST, "cid-1", null);

        PipelineProjectionResult result = projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(result).isInstanceOf(NoOpResult.class);
        assertThat(((NoOpResult) result).reason()).contains("fileName");
    }

    @Test
    void parserOutputHappyPathWithoutCurrentItemReturnsParsed() {
        PipelineEvent event = coreEvent("hex-par-2", "par-2",
                PipelineStage.WORKER_MESSAGING_REQUEST, "cid-2", "f-2.xml");
        ParsedXmlData xml = new ParsedXmlData("exchangeRate",
                Map.of("fromCurrencyId", "USD"));
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.of(xml),
                Optional.empty(), Optional.empty());

        ParserOutputResult p = (ParserOutputResult) projection.project(event, ctx);

        assertThat(p.fileName()).isEqualTo("f-2.xml");
        assertThat(p.correlationId()).isEqualTo("cid-2");
        assertThat(p.entity()).isEqualTo("exchangeRate");
        assertThat(p.nextItemStatus()).isEqualTo(PipelineItemStatus.PARSED);
        assertThat(p.parsed().messageId()).isEqualTo("par-2");
        assertThat(p.parsed().data()).containsEntry("fromCurrencyId", "USD");
        assertThat(p.parsed().eventId()).isEqualTo("hex-par-2");
    }

    @Test
    void parserOutputWithPendingItemTransitionsToAccepted() {
        PipelineEvent event = coreEvent("hex-par-3", "par-3",
                PipelineStage.WORKER_MESSAGING_REQUEST, "cid-3", "f-3.xml");
        PipelineItem pending = new PipelineItem("f-3.xml", "cid-3", null, null,
                List.of(), 1, PipelineItemStatus.PARSED_PENDING, NOW);
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.of(pending),
                Optional.empty(),
                Optional.of(new ParsedXmlData("exchangeRate", Map.of())),
                Optional.empty(), Optional.empty());

        ParserOutputResult p = (ParserOutputResult) projection.project(event, ctx);

        assertThat(p.nextItemStatus()).isEqualTo(PipelineItemStatus.ACCEPTED);
    }

    @Test
    void parserOutputWithAlreadyAcceptedItemStaysAccepted() {
        PipelineEvent event = coreEvent("hex-par-4", "par-4",
                PipelineStage.WORKER_MESSAGING_REQUEST, "cid-4", "f-4.xml");
        PipelineItem accepted = new PipelineItem("f-4.xml", "cid-4", "exrates", null,
                List.of(), 1, PipelineItemStatus.ACCEPTED, NOW);
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.of(accepted),
                Optional.empty(),
                Optional.of(new ParsedXmlData("exchangeRate", Map.of())),
                Optional.empty(), Optional.empty());

        ParserOutputResult p = (ParserOutputResult) projection.project(event, ctx);

        assertThat(p.nextItemStatus()).isEqualTo(PipelineItemStatus.ACCEPTED);
    }

    @Test
    void parserOutputPreservesEntityFromParsedXmlData() {
        PipelineEvent event = coreEvent("hex-par-5", "par-5",
                PipelineStage.WORKER_MESSAGING_REQUEST, "cid-5", "f-5.xml");
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.empty(),
                Optional.of(new ParsedXmlData("myCustomEntity", Map.of("k", "v"))),
                Optional.empty(), Optional.empty());

        ParserOutputResult p = (ParserOutputResult) projection.project(event, ctx);

        assertThat(p.entity()).isEqualTo("myCustomEntity");
    }

    @Test
    void parserOutputBatchProductPriceResolvesPricesEntity() {
        PipelineEvent event = coreEvent("hex-par-batch", "par-batch",
                PipelineStage.WORKER_MESSAGING_REQUEST, "cid-prices", "price-batch-0-0.xml");
        ParsedXmlData batchXml = new ParsedXmlData("Batch", Map.of(
                "rootElement", "Batch",
                "isBatch", true,
                "itemElement", "productPrice",
                "skuCount", 3,
                "skus", List.of("1033795447", "1033795455", "1033795463")));
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.empty(),
                Optional.of(batchXml),
                Optional.empty(), Optional.empty());

        ParserOutputResult p = (ParserOutputResult) projection.project(event, ctx);

        assertThat(p.entity()).isEqualTo("prices");
        assertThat(p.parsed().data())
                .containsEntry("isBatch", true)
                .containsEntry("itemElement", "productPrice")
                .containsEntry("skuCount", 3);
    }

    @Test
    void parserOutputWithoutParsedXmlStillUpsertsWithNullEntity() {
        // Design decision: empty parsedXml (adapter couldn't parse) still results in a
        // ParserOutputResult (not NoOp) so the item is upserted with entity=null and
        // data=empty; pre-refactor behaviour matches exactly.
        PipelineEvent event = coreEvent("hex-par-6", "par-6",
                PipelineStage.WORKER_MESSAGING_REQUEST, "cid-6", "f-6.xml");

        ParserOutputResult p = (ParserOutputResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(p.entity()).isNull();
        assertThat(p.parsed().data()).isEmpty();
    }

    // -- projectMessagingResponse -------------------------------------------------------

    @Test
    void messagingResponseWithoutFileNameReturnsNoOp() {
        PipelineEvent event = coreEvent("hex-res-1", "res-1",
                PipelineStage.WORKER_MESSAGING_RESPONSE, "cid-1", null);

        PipelineProjectionResult result = projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(result).isInstanceOf(NoOpResult.class);
        assertThat(((NoOpResult) result).reason()).contains("fileName");
    }

    @Test
    void messagingResponseWithEmptyAckDefaultsToZeroAccepted() {
        PipelineEvent event = coreEvent("hex-res-2", "res-2",
                PipelineStage.WORKER_MESSAGING_RESPONSE, "cid-2", "f-2.xml");

        MessagingResponseResult r = (MessagingResponseResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(r.response().acceptedCount()).isEqualTo(0);
        assertThat(r.ifResponseAdded().acceptedInc()).isEqualTo(0);
        assertThat(r.ifResponseAdded().respondedInc()).isEqualTo(1);
    }

    @Test
    void messagingResponseWithAcceptedCountFiveSetsAcceptedInc() {
        PipelineEvent event = coreEvent("hex-res-3", "res-3",
                PipelineStage.WORKER_MESSAGING_RESPONSE, "cid-3", "f-3.xml");
        PipelineProjectionContext ctx = new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new ResponseAck(5)), Optional.empty());

        MessagingResponseResult r = (MessagingResponseResult) projection.project(event, ctx);

        assertThat(r.response().acceptedCount()).isEqualTo(5);
        assertThat(r.ifResponseAdded().acceptedInc()).isEqualTo(5);
    }

    @Test
    void messagingResponseWithoutCorrelationIdSkipsReconcile() {
        PipelineEvent event = coreEvent("hex-res-4", "res-4",
                PipelineStage.WORKER_MESSAGING_RESPONSE, null, "f-4.xml");

        MessagingResponseResult r = (MessagingResponseResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(r.correlationId()).isNull();
        assertThat(r.ifResponseAdded().reconcileRunStatusAfter()).isFalse();
    }

    @Test
    void messagingResponseWithCorrelationIdEnablesReconcile() {
        PipelineEvent event = coreEvent("hex-res-5", "res-5",
                PipelineStage.WORKER_MESSAGING_RESPONSE, "cid-5", "f-5.xml");

        MessagingResponseResult r = (MessagingResponseResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(r.ifResponseAdded().reconcileRunStatusAfter()).isTrue();
    }

    @Test
    void messagingResponsePayloadFieldsCarryOverToResponseRecord() {
        PipelineEvent event = coreEvent("hex-res-6", "res-6",
                PipelineStage.WORKER_MESSAGING_RESPONSE, "cid-6", "f-6.xml");

        MessagingResponseResult r = (MessagingResponseResult) projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(r.response().messageId()).isEqualTo("res-6");
        assertThat(r.response().publishedAt()).isEqualTo(event.publishTime());
        assertThat(r.response().eventId()).isEqualTo("hex-res-6");
    }

    // -- projectDlq ---------------------------------------------------------------------

    @Test
    void dlqWithoutCorrelationIdReturnsNoOp() {
        PipelineEvent event = coreEvent("hex-dlq-1", "dlq-1",
                PipelineStage.DLQ, null, null);

        PipelineProjectionResult result = projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(result).isInstanceOf(NoOpResult.class);
        assertThat(((NoOpResult) result).reason()).contains("correlationId");
    }

    @Test
    void dlqInfersEntityFromListenerWhenModuleNameBlank() {
        PipelineEvent event = new PipelineEvent(
                "hex-dlq-2",
                "orchestrator-prices-dlq",
                PipelineStage.DLQ,
                "dlq-msg-2",
                "cid-dlq-2",
                null,
                null,
                Map.of("CloudPubSubDeadLetterSourceDeliveryCount", "5"),
                "{}",
                NOW,
                NOW);

        PipelineProjectionResult result = projection.project(event,
                PipelineProjectionContext.empty());

        assertThat(result).isInstanceOf(DlqResult.class);
        DlqResult dlq = (DlqResult) result;
        assertThat(dlq.correlationId()).isEqualTo("cid-dlq-2");
        assertThat(dlq.entity()).isEqualTo("prices");
        assertThat(dlq.lastEventAt()).isEqualTo(NOW);
    }

    // -- nextItemStatusAfterResponse ----------------------------------------------------

    @Test
    void nextStatusAfterResponseWithoutParsedIsPendingState() {
        PipelineItem noParsed = new PipelineItem("f.xml", "cid", null, null,
                List.of(), 1, PipelineItemStatus.PARSED_PENDING, NOW);

        assertThat(projection.nextItemStatusAfterResponse(noParsed, 1))
                .isEqualTo(PipelineItemStatus.PARSED_PENDING);
    }

    @Test
    void nextStatusAfterResponseWithAcceptedCountFiveIsAccepted() {
        PipelineItem.Parsed parsed = new PipelineItem.Parsed("m", null, NOW, Map.of(), null);
        PipelineItem withParsed = new PipelineItem("f.xml", "cid", "exrates", parsed,
                List.of(), 1, PipelineItemStatus.PARSED, NOW);

        assertThat(projection.nextItemStatusAfterResponse(withParsed, 5))
                .isEqualTo(PipelineItemStatus.ACCEPTED);
    }

    @Test
    void nextStatusAfterResponseWithAcceptedCountZeroIsRejected() {
        PipelineItem.Parsed parsed = new PipelineItem.Parsed("m", null, NOW, Map.of(), null);
        PipelineItem withParsed = new PipelineItem("f.xml", "cid", "exrates", parsed,
                List.of(), 1, PipelineItemStatus.PARSED, NOW);

        assertThat(projection.nextItemStatusAfterResponse(withParsed, 0))
                .isEqualTo(PipelineItemStatus.REJECTED);
    }

    // -- reconcileRunStatus -------------------------------------------------------------

    @Test
    void reconcileWithoutCountersReturnsEmpty() {
        PipelineRun run = new PipelineRun("cid", "exrates", null, List.of(), null,
                PipelineRunStatus.IN_PROGRESS, NOW, NOW, NOW, null);

        assertThat(projection.reconcileRunStatus(run)).isEmpty();
    }

    @Test
    void reconcileWithoutExpectedItemsReturnsEmpty() {
        PipelineRun.Counters c = new PipelineRun.Counters(null, 1, 1, 1);
        PipelineRun run = runWithCounters(c);

        assertThat(projection.reconcileRunStatus(run)).isEmpty();
    }

    @Test
    void reconcileWithZeroExpectedItemsReturnsEmpty() {
        PipelineRun.Counters c = new PipelineRun.Counters(0, 1, 1, 1);
        PipelineRun run = runWithCounters(c);

        assertThat(projection.reconcileRunStatus(run)).isEmpty();
    }

    @Test
    void reconcileWithRespondedLessThanExpectedReturnsEmpty() {
        PipelineRun.Counters c = new PipelineRun.Counters(5, 5, 3, 3);
        PipelineRun run = runWithCounters(c);

        assertThat(projection.reconcileRunStatus(run)).isEmpty();
    }

    @Test
    void reconcileWithAcceptedEqualToExpectedReturnsCompleted() {
        PipelineRun.Counters c = new PipelineRun.Counters(5, 5, 5, 5);
        PipelineRun run = runWithCounters(c);

        assertThat(projection.reconcileRunStatus(run))
                .contains(PipelineRunStatus.COMPLETED);
    }

    @Test
    void reconcileWithAcceptedGreaterThanExpectedReturnsCompleted() {
        // Defensive — real pipelines shouldn't go over, but if they do we don't flip
        // to PARTIAL.
        PipelineRun.Counters c = new PipelineRun.Counters(5, 5, 5, 6);
        PipelineRun run = runWithCounters(c);

        assertThat(projection.reconcileRunStatus(run))
                .contains(PipelineRunStatus.COMPLETED);
    }

    @Test
    void reconcileWithRespondedEqualButAcceptedLessReturnsPartial() {
        PipelineRun.Counters c = new PipelineRun.Counters(5, 5, 5, 3);
        PipelineRun run = runWithCounters(c);

        assertThat(projection.reconcileRunStatus(run))
                .contains(PipelineRunStatus.PARTIAL);
    }

    @Test
    void reconcileWithNullRespondedTreatsAsZero() {
        PipelineRun.Counters c = new PipelineRun.Counters(5, null, null, null);
        PipelineRun run = runWithCounters(c);

        assertThat(projection.reconcileRunStatus(run)).isEmpty();
    }

    @Test
    void reconcilePricesBatchRunCompletesWhenRespondedReachesParsedEvenBelowExpectedLines() {
        // In prices, expectedItems counts lines in the .dat (e.g. 500) while parsed/responded
        // count XML batches (e.g. 2 batches of 3 SKUs).
        PipelineRun.Counters c = new PipelineRun.Counters(500, 2, 2, 6);
        PipelineRun run = new PipelineRun("cid-prices", "prices", null, List.of(), c,
                PipelineRunStatus.IN_PROGRESS, NOW, NOW, NOW, null);

        assertThat(projection.reconcileRunStatus(run))
                .contains(PipelineRunStatus.COMPLETED);
    }

    @Test
    void reconcilePricesBatchRunReturnsPartialWhenSomeBatchesFailed() {
        PipelineRun.Counters c = new PipelineRun.Counters(500, 3, 3, 1);
        PipelineRun run = new PipelineRun("cid-prices-partial", "prices", null, List.of(), c,
                PipelineRunStatus.IN_PROGRESS, NOW, NOW, NOW, null);

        assertThat(projection.reconcileRunStatus(run))
                .contains(PipelineRunStatus.PARTIAL);
    }

    @Test
    void reconcilePricesBatchRunWaitsUntilAllResponsesAndDeclaredChunksArrive() {
        PipelineRun.Counters pendingResponses = new PipelineRun.Counters(500, 3, 2, 6);
        PipelineRun runPending = new PipelineRun("cid-prices-wait", "prices", null, List.of(),
                pendingResponses, PipelineRunStatus.IN_PROGRESS, NOW, NOW, NOW, null);
        assertThat(projection.reconcileRunStatus(runPending)).isEmpty();

        // Multi-chunk run where chunk 0 of 2 finished before chunk 1 was registered:
        PipelineRun.Chunk chunk0Of2 = new PipelineRun.Chunk(0, 2, 1, 250, "prices/f.dat", "m-0");
        PipelineRun.Counters chunk0Done = new PipelineRun.Counters(250, 2, 2, 6);
        PipelineRun runMissingChunk = new PipelineRun("cid-prices-chunks", "prices", null,
                List.of(chunk0Of2), chunk0Done, PipelineRunStatus.IN_PROGRESS, NOW, NOW, NOW, null);
        assertThat(projection.reconcileRunStatus(runMissingChunk)).isEmpty();
    }

    @Test
    void reconcilePricesBatchRunReopensToInProgressWhenNewBatchParsedAfterCompleted() {
        PipelineRun.Counters secondBatchArrived = new PipelineRun.Counters(500, 2, 1, 10);
        PipelineRun completedRun = new PipelineRun("cid-prices-reopen", "prices", null, List.of(),
                secondBatchArrived, PipelineRunStatus.COMPLETED, NOW, NOW, NOW, NOW);

        assertThat(projection.reconcileRunStatus(completedRun))
                .contains(PipelineRunStatus.IN_PROGRESS);
    }

    // -- helpers ------------------------------------------------------------------------

    private static PipelineEvent coreEvent(String id, String messageId, PipelineStage stage,
                                           String correlationId, String fileName) {
        return coreEvent(id, messageId, stage, correlationId, fileName, Map.of());
    }

    private static PipelineEvent coreEvent(String id, String messageId, PipelineStage stage,
                                           String correlationId, String fileName,
                                           Map<String, String> attrs) {
        return new PipelineEvent(
                id,
                listenerFor(stage),
                stage,
                messageId,
                correlationId,
                fileName,
                "exrates",
                attrs,
                null, // payloadRaw — projection never reads it directly
                NOW,
                NOW);
    }

    private static String listenerFor(PipelineStage stage) {
        return switch (stage) {
            case GCS_UPLOAD -> "gcs-upload";
            case ORCHESTRATOR -> "orchestrator-exrates";
            case WORKER_MESSAGING_REQUEST -> "worker-messaging-request";
            case WORKER_MESSAGING_RESPONSE -> "worker-messaging-response";
            case DLQ -> "orchestrator-prices-dlq";
        };
    }

    private static PipelineRun runWithCounters(PipelineRun.Counters c) {
        return new PipelineRun("cid", "exrates", null, List.of(), c,
                PipelineRunStatus.IN_PROGRESS, NOW, NOW, NOW, null);
    }
}
