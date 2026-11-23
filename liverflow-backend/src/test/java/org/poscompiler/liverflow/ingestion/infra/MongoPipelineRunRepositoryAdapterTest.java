package org.poscompiler.liverflow.ingestion.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.bson.BsonInt32;
import org.bson.BsonValue;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.shared.core.model.EntityStatusCount;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunCounter;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;
import org.poscompiler.liverflow.ingestion.infra.mapper.PipelineRunDocumentMapper;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import com.mongodb.client.result.UpdateResult;

/**
 * Unit tests for {@link MongoPipelineRunRepositoryAdapter}. Uses Mockito for
 * {@link MongoTemplate}; the mapper is used real ({@link PipelineRunDocumentMapper} is a
 * stateless component). End-to-end run lifecycle against a real Mongo is exercised by
 * {@code PipelineMongoIntegrationTest}.
 */
class MongoPipelineRunRepositoryAdapterTest {

    private MongoTemplate mongoTemplate;
    private PipelineRunDocumentMapper mapper;
    private MongoPipelineRunRepositoryAdapter adapter;

    @BeforeEach
    void setUp() {
        mongoTemplate = mock(MongoTemplate.class);
        mapper = new PipelineRunDocumentMapper();
        adapter = new MongoPipelineRunRepositoryAdapter(mongoTemplate, mapper);
    }

    // -- findById --------------------------------------------------------------------

    @Test
    void findByIdWithNullReturnsEmpty() {
        assertTrue(adapter.findById(null).isEmpty());
        verifyNoInteractions(mongoTemplate);
    }

    @Test
    void findByIdDelegatesAndMaps() {
        var doc = new org.poscompiler.liverflow.shared.persistence.model.PipelineRun();
        doc.setCorrelationId("cid-1");
        doc.setStatus(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.COMPLETED);
        when(mongoTemplate.findById("cid-1",
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class))
                .thenReturn(doc);

        Optional<PipelineRun> result = adapter.findById("cid-1");

        assertTrue(result.isPresent());
        assertEquals("cid-1", result.get().correlationId());
        assertEquals(PipelineRunStatus.COMPLETED, result.get().status());
    }

    @Test
    void findByIdNotFoundReturnsEmpty() {
        when(mongoTemplate.findById(any(), eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class)))
                .thenReturn(null);

        assertTrue(adapter.findById("missing").isEmpty());
    }

    // -- backfillUploadEventId -------------------------------------------------------

    @Test
    void backfillWithNullArgsReturnsEmpty() {
        assertTrue(adapter.backfillUploadEventId(null, "a").isEmpty());
        assertTrue(adapter.backfillUploadEventId("gcs-1", null).isEmpty());
        verifyNoInteractions(mongoTemplate);
    }

    @Test
    void backfillBuildsFilterWithUploadEventIdNullGuardAndReturnsMatchedCid() {
        String uploadHex = new ObjectId().toHexString();
        var matchedDoc = new org.poscompiler.liverflow.shared.persistence.model.PipelineRun();
        matchedDoc.setCorrelationId("cid-matched");

        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class)))
                .thenReturn(matchedDoc);

        Optional<String> result = adapter.backfillUploadEventId("gcs-msg-1", uploadHex);

        assertEquals(Optional.of("cid-matched"), result);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        ArgumentCaptor<FindAndModifyOptions> optionsCaptor =
                ArgumentCaptor.forClass(FindAndModifyOptions.class);
        verify(mongoTemplate).findAndModify(queryCaptor.capture(), updateCaptor.capture(),
                optionsCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));

        Document queryDoc = queryCaptor.getValue().getQueryObject();
        assertEquals("gcs-msg-1", queryDoc.get("source.gcsMessageId"));
        assertNull(queryDoc.get("source.uploadEventId"), "guard: uploadEventId must be null");
        assertTrue(queryDoc.containsKey("source.uploadEventId"),
                "guard predicate must be present in query filter");

        Document setDoc = (Document) updateCaptor.getValue().getUpdateObject().get("$set");
        assertEquals(new ObjectId(uploadHex), setDoc.get("source.uploadEventId"));

        assertTrue(optionsCaptor.getValue().isReturnNew());
    }

    @Test
    void backfillWithNoMatchReturnsEmpty() {
        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class)))
                .thenReturn(null);

        assertTrue(adapter.backfillUploadEventId("gcs-x", new ObjectId().toHexString()).isEmpty());
    }

    // -- upsertFromOrchestrator ------------------------------------------------------

    @Test
    void upsertFromOrchestratorReturnsTrueOnInsertFalseOnUpdate() {
        PipelineProjectionResult.OrchestratorResult result = sampleOrchestratorResult("cid-ins");

        BsonValue upsertedId = new BsonInt32(42);
        UpdateResult inserted = mock(UpdateResult.class);
        when(inserted.getUpsertedId()).thenReturn(upsertedId);
        UpdateResult updated = mock(UpdateResult.class);
        when(updated.getUpsertedId()).thenReturn(null);

        when(mongoTemplate.upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class)))
                .thenReturn(inserted).thenReturn(updated);

        assertTrue(adapter.upsertFromOrchestrator(result));
        assertFalse(adapter.upsertFromOrchestrator(result));
    }

    @Test
    void upsertFromOrchestratorBuildsExpectedUpdate() {
        PipelineProjectionResult.OrchestratorResult result = sampleOrchestratorResult("cid-build");

        UpdateResult r = mock(UpdateResult.class);
        when(r.getUpsertedId()).thenReturn(null);
        when(mongoTemplate.upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class)))
                .thenReturn(r);

        adapter.upsertFromOrchestrator(result);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).upsert(queryCaptor.capture(), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));

        assertEquals("cid-build", queryCaptor.getValue().getQueryObject().get("_id"));

        Document updateDoc = updateCaptor.getValue().getUpdateObject();
        Document setOnInsert = (Document) updateDoc.get("$setOnInsert");
        assertEquals("cid-build", setOnInsert.get("_id"));
        assertEquals(0, setOnInsert.get("counters.parsed"));
        assertEquals(0, setOnInsert.get("counters.responded"));
        assertEquals(0, setOnInsert.get("counters.accepted"));
        assertEquals(0, setOnInsert.get("counters.dlq"));

        Document set = (Document) updateDoc.get("$set");
        assertEquals("exchangeRate", set.get("entity"));
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.DISPATCHED,
                set.get("status"));
        assertNotNull(set.get("source"));

        Document inc = (Document) updateDoc.get("$inc");
        assertEquals(5, inc.get("counters.expectedItems"));

        Document addToSet = (Document) updateDoc.get("$addToSet");
        assertNotNull(addToSet.get("chunks"));
    }

    @Test
    void upsertFromOrchestratorControlSetsControlExpectedItemsAndCompletedAtOnMismatch() {
        String eventHex = new ObjectId().toHexString();
        Instant now = Instant.parse("2026-10-16T12:00:05Z");
        var result = new PipelineProjectionResult.OrchestratorControlResult(
                "cid-ctrl",
                "prices",
                new PipelineRun.Source("SAP_GCS_FILE", "gs://bkt/prices/p.dat", "bkt", "prices/p.dat",
                        null, null, null, null, null, null, eventHex),
                new PipelineRun.Control("[1000]", 1000, 995, false, -5, "ABORTED_CONTROL_MISMATCH", 0, eventHex),
                now, now, now, 995, PipelineRunStatus.CONTROL_MISMATCH);

        UpdateResult r = mock(UpdateResult.class);
        when(r.getUpsertedId()).thenReturn(new BsonInt32(1));
        when(mongoTemplate.upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class)))
                .thenReturn(r);

        assertTrue(adapter.upsertFromOrchestratorControl(result));

        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).upsert(any(Query.class), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));

        Document set = (Document) updateCaptor.getValue().getUpdateObject().get("$set");
        assertEquals(995, set.get("counters.expectedItems"));
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.CONTROL_MISMATCH,
                set.get("status"));
        assertEquals(now, set.get("completedAt"));
        assertNotNull(set.get("control"));
    }

    @Test
    void updateFromParserTelemetryAndWorkerPersistenceBuildExpectedUpdates() {
        Instant now = Instant.parse("2026-10-16T12:00:10Z");
        var telResult = new PipelineProjectionResult.ParserTelemetryResult(
                "cid-tel",
                "prices",
                new PipelineRun.ParserTelemetry(500, 500, 498, 2, 0, 1, List.of(0), List.of(), List.of()),
                now,
                PipelineRunStatus.IN_PROGRESS);
        adapter.updateFromParserTelemetry(telResult);

        var wpResult = new PipelineProjectionResult.WorkerPersistenceResult(
                "cid-tel",
                "prices",
                new PipelineRun.WorkerPersistence("prices", "priceBatches", 498, 0, 0, 498, 0, 0, 0, 1,
                        List.of(0), List.of(), List.of()),
                now,
                PipelineRunStatus.COMPLETED);
        adapter.updateFromWorkerPersistence(wpResult);

        verify(mongoTemplate, org.mockito.Mockito.times(2)).upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));
    }

    // -- incrementCounter ------------------------------------------------------------

    @Test
    void incrementParsedCounterSeedsOtherCountersAndSetsLastEventAt() {
        Instant now = Instant.parse("2026-10-16T12:00:05Z");

        adapter.incrementCounter("cid-p", PipelineRunCounter.PARSED, 1, now);

        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).upsert(any(Query.class), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));

        Document update = updateCaptor.getValue().getUpdateObject();
        Document setOnInsert = (Document) update.get("$setOnInsert");
        assertEquals("cid-p", setOnInsert.get("_id"));
        assertEquals(0, setOnInsert.get("counters.responded"));
        assertEquals(0, setOnInsert.get("counters.accepted"));
        assertEquals(0, setOnInsert.get("counters.dlq"));
        assertFalse(setOnInsert.containsKey("counters.parsed"),
                "target of $inc must NOT appear in $setOnInsert (Mongo error 40)");

        Document inc = (Document) update.get("$inc");
        assertEquals(1, inc.get("counters.parsed"));

        Document set = (Document) update.get("$set");
        assertEquals(now, set.get("lastEventAt"));
    }

    @Test
    void incrementDlqCounterSeedsOtherCountersAndEntityOnInsertWithoutPromotingStatus() {
        Instant now = Instant.parse("2026-10-16T12:00:05Z");

        adapter.incrementCounter("cid-dlq", PipelineRunCounter.DLQ, 1, now, "prices");

        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).upsert(any(Query.class), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));

        Document update = updateCaptor.getValue().getUpdateObject();
        Document setOnInsert = (Document) update.get("$setOnInsert");
        assertEquals("cid-dlq", setOnInsert.get("_id"));
        assertEquals("prices", setOnInsert.get("entity"));
        assertEquals(0, setOnInsert.get("counters.parsed"));
        assertEquals(0, setOnInsert.get("counters.responded"));
        assertEquals(0, setOnInsert.get("counters.accepted"));
        assertFalse(setOnInsert.containsKey("counters.dlq"),
                "target of $inc must NOT appear in $setOnInsert (Mongo error 40)");

        Document inc = (Document) update.get("$inc");
        assertEquals(1, inc.get("counters.dlq"));

        Document set = (Document) update.get("$set");
        assertEquals(now, set.get("lastEventAt"));

        verify(mongoTemplate, org.mockito.Mockito.never()).updateFirst(any(Query.class),
                any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));
    }

    @Test
    void incrementParsedTriggersDispatchedToInProgressPromotion() {
        adapter.incrementCounter("cid-p", PipelineRunCounter.PARSED, 1, null);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).updateFirst(queryCaptor.capture(), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));

        Document queryDoc = queryCaptor.getValue().getQueryObject();
        assertEquals("cid-p", queryDoc.get("_id"));
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.DISPATCHED,
                queryDoc.get("status"));

        Document set = (Document) updateCaptor.getValue().getUpdateObject().get("$set");
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.IN_PROGRESS,
                set.get("status"));
    }

    @Test
    void incrementRespondedTriggersDispatchedToInProgressPromotion() {
        adapter.incrementCounter("cid-r", PipelineRunCounter.RESPONDED, 1, null);
        verify(mongoTemplate).updateFirst(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));
    }

    @Test
    void incrementAcceptedDoesNotTriggerPromotion() {
        adapter.incrementCounter("cid-a", PipelineRunCounter.ACCEPTED, 1, null);
        verify(mongoTemplate, org.mockito.Mockito.never()).updateFirst(any(Query.class),
                any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));
    }

    @Test
    void incrementExpectedItemsDoesNotTriggerPromotion() {
        adapter.incrementCounter("cid-e", PipelineRunCounter.EXPECTED_ITEMS, 5, null);
        verify(mongoTemplate, org.mockito.Mockito.never()).updateFirst(any(Query.class),
                any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));
    }

    @Test
    void incrementCounterWithoutLastEventAtOmitsSet() {
        adapter.incrementCounter("cid-no-ts", PipelineRunCounter.ACCEPTED, 1, null);

        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).upsert(any(Query.class), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));

        Document update = updateCaptor.getValue().getUpdateObject();
        assertFalse(update.containsKey("$set"),
                "no lastEventAt → no $set clause");
    }

    // -- updateStatus ----------------------------------------------------------------

    @Test
    void updateStatusSetsStatusAndCompletedAt() {
        Instant completedAt = Instant.parse("2026-10-16T12:00:10Z");

        adapter.updateStatus("cid-done", PipelineRunStatus.COMPLETED, completedAt);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).updateFirst(queryCaptor.capture(), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class));

        assertEquals("cid-done", queryCaptor.getValue().getQueryObject().get("_id"));

        Document set = (Document) updateCaptor.getValue().getUpdateObject().get("$set");
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.COMPLETED,
                set.get("status"));
        assertEquals(completedAt, set.get("completedAt"));
    }

    // -- countRunsByEntityAndStatus --------------------------------------------------

    @Test
    void countRunsByEntityAndStatusMapsFlattenedAndNestedIdDocuments() {
        Document flattened = new Document("entity", "exrates")
                .append("status", "COMPLETED")
                .append("count", 12);
        Document nestedWithNullEntity = new Document(
                "_id", new Document("entity", null).append("status", "IN_PROGRESS"))
                .append("count", 3L);

        AggregationResults<Document> aggResults =
                new AggregationResults<>(List.of(flattened, nestedWithNullEntity), new Document());
        when(mongoTemplate.aggregate(
                any(Aggregation.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class),
                eq(Document.class)))
                .thenReturn(aggResults);

        List<EntityStatusCount> result = adapter.countRunsByEntityAndStatus();

        assertEquals(List.of(
                new EntityStatusCount("exrates", PipelineRunStatus.COMPLETED, 12),
                new EntityStatusCount(null, PipelineRunStatus.IN_PROGRESS, 3)), result);
    }

    @Test
    void countRunsByEntityAndStatusReturnsEmptyListWhenNoResults() {
        when(mongoTemplate.aggregate(
                any(Aggregation.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class),
                eq(Document.class)))
                .thenReturn(new AggregationResults<>(List.of(), new Document()));

        assertTrue(adapter.countRunsByEntityAndStatus().isEmpty());
    }

    // -- Helpers ---------------------------------------------------------------------

    private PipelineProjectionResult.OrchestratorResult sampleOrchestratorResult(String cid) {
        return new PipelineProjectionResult.OrchestratorResult(
                cid,
                "exchangeRate",
                new PipelineRun.Source("bucket", "obj", "gen", "gcs-msg", 100L, "md5",
                        null, new ObjectId().toHexString()),
                new PipelineRun.Chunk(0, 1, 1, 100, "/tmp/f.xml", "msg-f"),
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"),
                Instant.parse("2026-10-16T12:00:01Z"),
                5,
                PipelineRunStatus.DISPATCHED);
    }
}
