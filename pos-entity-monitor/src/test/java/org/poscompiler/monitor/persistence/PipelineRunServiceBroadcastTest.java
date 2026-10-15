package org.poscompiler.monitor.persistence;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.poscompiler.monitor.persistence.model.PipelineRun;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.ws.PipelineChangeBroadcaster;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import com.mongodb.client.result.UpdateResult;

/**
 * Unit tests that pin down the exact calls to {@link PipelineChangeBroadcaster} that each
 * branch of {@link PipelineRunService#apply(PipelineEvent)} must make.
 *
 * <p>Mongo is stubbed with Mockito — this test runs without Docker and complements
 * {@code PipelineMongoIntegrationTest}'s end-to-end coverage. The rationale for every
 * branch is in {@code add-monitor-realtime-websocket/design.md D3} ("write-then-notify at
 * the end of each apply branch").
 */
class PipelineRunServiceBroadcastTest {

    private MongoTemplate mongo;
    private PipelineEventRepository eventRepo;
    private PipelineChangeBroadcaster broadcaster;
    private PipelineRunService service;

    @BeforeEach
    void setUp() {
        mongo = mock(MongoTemplate.class);
        eventRepo = mock(PipelineEventRepository.class);
        broadcaster = mock(PipelineChangeBroadcaster.class);
        service = new PipelineRunService(mongo, eventRepo, broadcaster);
    }

    // -- applyGcsUpload -----------------------------------------------------------------

    @Test
    void gcsUploadWithMatchingRunBroadcastsRunUpdated() {
        PipelineRun matched = new PipelineRun();
        matched.setCorrelationId("cid-match");
        when(mongo.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(PipelineRun.class)))
                .thenReturn(matched);

        service.applyGcsUpload(event("gcs-msg-1", PipelineStage.GCS_UPLOAD, null, null));

        verify(broadcaster).runUpdated("cid-match");
    }

    @Test
    void gcsUploadWithoutMatchingRunDoesNotBroadcast() {
        when(mongo.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class), eq(PipelineRun.class)))
                .thenReturn(null);

        service.applyGcsUpload(event("gcs-msg-2", PipelineStage.GCS_UPLOAD, null, null));

        verify(broadcaster, never()).runUpdated(any());
        verify(broadcaster, never()).runCreated(any());
        verify(broadcaster, never()).itemUpdated(any(), any());
    }

    // -- applyOrchestrator --------------------------------------------------------------

    @Test
    void orchestratorInsertBroadcastsRunCreated() {
        when(eventRepo.findByStageAndMessageId(eq(PipelineStage.GCS_UPLOAD), any()))
                .thenReturn(Optional.empty());
        UpdateResult insertResult = mock(UpdateResult.class);
        when(insertResult.getUpsertedId()).thenReturn(mock(org.bson.BsonValue.class));
        when(mongo.upsert(any(Query.class), any(Update.class), eq(PipelineRun.class)))
                .thenReturn(insertResult);

        service.applyOrchestrator(orchestratorEvent("cid-new"));

        verify(broadcaster).runCreated("cid-new");
        verify(broadcaster, never()).runUpdated(any());
    }

    @Test
    void orchestratorUpdateBroadcastsRunUpdated() {
        when(eventRepo.findByStageAndMessageId(eq(PipelineStage.GCS_UPLOAD), any()))
                .thenReturn(Optional.empty());
        UpdateResult updateResult = mock(UpdateResult.class);
        when(updateResult.getUpsertedId()).thenReturn(null);
        when(updateResult.getModifiedCount()).thenReturn(1L);
        when(mongo.upsert(any(Query.class), any(Update.class), eq(PipelineRun.class)))
                .thenReturn(updateResult);

        service.applyOrchestrator(orchestratorEvent("cid-existing"));

        verify(broadcaster).runUpdated("cid-existing");
        verify(broadcaster, never()).runCreated(any());
    }

    @Test
    void orchestratorWithoutCorrelationIdDoesNotBroadcast() {
        service.applyOrchestrator(event("orch-msg", PipelineStage.ORCHESTRATOR, null, null));

        verify(broadcaster, never()).runCreated(any());
        verify(broadcaster, never()).runUpdated(any());
    }

    // -- applyParserOutput --------------------------------------------------------------

    @Test
    void parserOutputBroadcastsItemUpdatedThenRunUpdated() {
        // No existing item ⇒ null; the service treats it as a fresh insert in PARSED.
        when(mongo.findById(any(), eq(PipelineItem.class))).thenReturn(null);

        service.applyParserOutput(parserEvent("file-1.xml", "cid-1"));

        verify(broadcaster).itemUpdated("file-1.xml", "cid-1");
        verify(broadcaster).runUpdated("cid-1");
        verify(broadcaster, never()).runCreated(any());
    }

    @Test
    void parserOutputWithoutCorrelationIdOnlyBroadcastsItem() {
        when(mongo.findById(any(), eq(PipelineItem.class))).thenReturn(null);

        service.applyParserOutput(parserEvent("file-2.xml", null));

        verify(broadcaster).itemUpdated("file-2.xml", null);
        verify(broadcaster, never()).runUpdated(any());
    }

    @Test
    void parserOutputPropagatesMongoFailureAndSkipsBroadcast() {
        // Simulate a Mongo exception during the item upsert. The service does not catch,
        // so the exception propagates — the broadcaster must NOT have been invoked.
        when(mongo.findById(any(), eq(PipelineItem.class))).thenReturn(null);
        org.mockito.Mockito.doThrow(new RuntimeException("boom"))
                .when(mongo).upsert(any(Query.class), any(Update.class), eq(PipelineItem.class));

        try {
            service.applyParserOutput(parserEvent("file-fail.xml", "cid-fail"));
            org.junit.jupiter.api.Assertions.fail("expected exception");
        } catch (RuntimeException expected) {
            // ok
        }
        verify(broadcaster, never()).itemUpdated(any(), any());
        verify(broadcaster, never()).runUpdated(any());
    }

    // -- applyMessagingResponse ---------------------------------------------------------

    @Test
    void messagingResponseFirstTimeBroadcastsItemAndRunUpdated() {
        UpdateResult pushResult = mock(UpdateResult.class);
        when(pushResult.getUpsertedId()).thenReturn(null);
        when(pushResult.getModifiedCount()).thenReturn(1L);
        when(mongo.upsert(any(Query.class), any(Update.class), eq(PipelineItem.class)))
                .thenReturn(pushResult);
        // After the push the service does a findById on PipelineItem for status transition.
        PipelineItem item = new PipelineItem();
        PipelineItem.Parsed parsed = new PipelineItem.Parsed();
        item.setParsed(parsed);
        when(mongo.findById(eq("file-r1.xml"), eq(PipelineItem.class))).thenReturn(item);
        // incrementRunCounter uses an upsert too; make it return a benign result.
        UpdateResult counterResult = mock(UpdateResult.class);
        when(counterResult.getUpsertedId()).thenReturn(null);
        when(counterResult.getModifiedCount()).thenReturn(1L);
        when(mongo.upsert(any(Query.class), any(Update.class), eq(PipelineRun.class)))
                .thenReturn(counterResult);

        service.applyMessagingResponse(responseEvent("file-r1.xml", "cid-r1", "[{\"acceptedCount\":1}]"));

        verify(broadcaster).itemUpdated("file-r1.xml", "cid-r1");
        verify(broadcaster).runUpdated("cid-r1");
    }

    @Test
    void messagingResponseReentryIsNoBroadcast() {
        // Pub/Sub re-delivery: dedupQuery misses the existing doc because the response
        // messageId is already in responses[]. Both counters are 0 ⇒ no mutation.
        UpdateResult noOpResult = mock(UpdateResult.class);
        when(noOpResult.getUpsertedId()).thenReturn(null);
        when(noOpResult.getModifiedCount()).thenReturn(0L);
        when(mongo.upsert(any(Query.class), any(Update.class), eq(PipelineItem.class)))
                .thenReturn(noOpResult);

        service.applyMessagingResponse(responseEvent("file-dup.xml", "cid-dup", "[{\"acceptedCount\":1}]"));

        verify(broadcaster, never()).itemUpdated(any(), any());
        verify(broadcaster, never()).runUpdated(any());
    }

    // -- helpers ------------------------------------------------------------------------

    private static PipelineEvent event(String messageId, PipelineStage stage,
                                       String correlationId, String fileName) {
        PipelineEvent evt = new PipelineEvent();
        evt.setId(new ObjectId());
        evt.setMessageId(messageId);
        evt.setStage(stage);
        evt.setListener(listenerFor(stage));
        evt.setCorrelationId(correlationId);
        evt.setFileName(fileName);
        evt.setPublishTime(Instant.parse("2026-10-15T14:52:00Z"));
        evt.setAttributes(Map.of());
        return evt;
    }

    private static PipelineEvent orchestratorEvent(String correlationId) {
        PipelineEvent evt = event("orch-" + correlationId, PipelineStage.ORCHESTRATOR,
                correlationId, null);
        Map<String, String> attrs = new HashMap<>();
        attrs.put("x-source-bucket", "test-bucket");
        attrs.put("x-source-object-id", "exrates/abc.dat");
        attrs.put("x-source-generation", "1");
        attrs.put("x-gcs-message-id", "gcs-msg");
        evt.setAttributes(attrs);
        evt.setPayloadRaw("{}");
        return evt;
    }

    private static PipelineEvent parserEvent(String fileName, String correlationId) {
        PipelineEvent evt = event("req-" + fileName, PipelineStage.WORKER_MESSAGING_REQUEST,
                correlationId, fileName);
        evt.setModuleName("exrates");
        evt.setPayloadRaw("<exchangeRate><fromCurrencyId>USD</fromCurrencyId></exchangeRate>");
        return evt;
    }

    private static PipelineEvent responseEvent(String fileName, String correlationId, String payload) {
        PipelineEvent evt = event("resp-" + fileName, PipelineStage.WORKER_MESSAGING_RESPONSE,
                correlationId, fileName);
        evt.setPayloadRaw(payload);
        return evt;
    }

    private static String listenerFor(PipelineStage stage) {
        return switch (stage) {
            case GCS_UPLOAD -> "gcs-upload";
            case ORCHESTRATOR -> "orchestrator-exrates";
            case WORKER_MESSAGING_REQUEST -> "worker-messaging-request";
            case WORKER_MESSAGING_RESPONSE -> "worker-messaging-response";
        };
    }
}
