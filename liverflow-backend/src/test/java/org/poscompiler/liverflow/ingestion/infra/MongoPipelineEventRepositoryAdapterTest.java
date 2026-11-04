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
import java.util.Map;
import java.util.Optional;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.ingestion.infra.mapper.PipelineEventDocumentMapper;
import org.poscompiler.liverflow.shared.persistence.PipelineEventRepository;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

/**
 * Unit tests for {@link MongoPipelineEventRepositoryAdapter}.
 */
class MongoPipelineEventRepositoryAdapterTest {

    private MongoTemplate mongoTemplate;
    private PipelineEventRepository repository;
    private PipelineEventDocumentMapper mapper;
    private MongoPipelineEventRepositoryAdapter adapter;

    @BeforeEach
    void setUp() {
        mongoTemplate = mock(MongoTemplate.class);
        repository = mock(PipelineEventRepository.class);
        mapper = new PipelineEventDocumentMapper();
        adapter = new MongoPipelineEventRepositoryAdapter(mongoTemplate, repository, mapper);
    }

    @Test
    void appendBuildsIdempotentUpsertAndReturnsCoreView() {
        PipelineEvent coreEvent = new PipelineEvent(
                null,
                "worker-messaging-request",
                PipelineStage.WORKER_MESSAGING_REQUEST,
                "msg-1",
                "cid-1",
                "exchangeRate-abc.xml",
                "exchangeRate",
                Map.of("x-correlation-id", "cid-1"),
                "<xml/>",
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"));

        ObjectId assignedId = new ObjectId();
        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent persistedDoc =
                mapper.toDocument(coreEvent);
        persistedDoc.setId(assignedId);

        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class)))
                .thenReturn(persistedDoc);

        PipelineEvent result = adapter.append(coreEvent);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        ArgumentCaptor<FindAndModifyOptions> optionsCaptor =
                ArgumentCaptor.forClass(FindAndModifyOptions.class);
        verify(mongoTemplate).findAndModify(queryCaptor.capture(), updateCaptor.capture(),
                optionsCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class));

        Document queryDoc = queryCaptor.getValue().getQueryObject();
        assertEquals("worker-messaging-request", queryDoc.get("listener"));
        assertEquals("msg-1", queryDoc.get("messageId"));

        assertTrue(optionsCaptor.getValue().isUpsert());
        assertTrue(optionsCaptor.getValue().isReturnNew());

        Document setOnInsert = (Document) updateCaptor.getValue().getUpdateObject().get("$setOnInsert");
        assertNotNull(setOnInsert);
        assertEquals("worker-messaging-request", setOnInsert.get("listener"));
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineStage.WORKER_MESSAGING_REQUEST,
                setOnInsert.get("stage"));
        assertEquals("msg-1", setOnInsert.get("messageId"));
        assertEquals("cid-1", setOnInsert.get("correlationId"));
        assertEquals("exchangeRate-abc.xml", setOnInsert.get("fileName"));
        assertEquals("exchangeRate", setOnInsert.get("moduleName"));
        assertEquals(Map.of("x-correlation-id", "cid-1"), setOnInsert.get("attributes"));
        assertEquals("<xml/>", setOnInsert.get("payloadRaw"));
        assertEquals(Instant.parse("2026-10-16T12:00:00Z"), setOnInsert.get("publishTime"));
        assertEquals(Instant.parse("2026-10-16T12:00:01Z"), setOnInsert.get("receivedAt"));

        assertEquals(assignedId.toHexString(), result.id());
        assertEquals("worker-messaging-request", result.listener());
        assertEquals(PipelineStage.WORKER_MESSAGING_REQUEST, result.stage());
        assertEquals("msg-1", result.messageId());
    }

    @Test
    void appendTolerantToNullOptionalAttributes() {
        PipelineEvent coreEvent = new PipelineEvent(
                null,
                "gcs-upload",
                PipelineStage.GCS_UPLOAD,
                "msg-gcs-1",
                null,
                null,
                null,
                Map.of(),
                "{}",
                Instant.parse("2026-10-16T12:00:00Z"),
                Instant.parse("2026-10-16T12:00:01Z"));

        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent persistedDoc =
                mapper.toDocument(coreEvent);
        persistedDoc.setId(new ObjectId());

        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class)))
                .thenReturn(persistedDoc);

        PipelineEvent result = adapter.append(coreEvent);

        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).findAndModify(any(Query.class), updateCaptor.capture(),
                any(FindAndModifyOptions.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class));

        Document setOnInsert = (Document) updateCaptor.getValue().getUpdateObject().get("$setOnInsert");
        assertNull(setOnInsert.get("correlationId"));
        assertNull(setOnInsert.get("fileName"));
        assertNull(setOnInsert.get("moduleName"));
        assertNotNull(result.id());
    }

    @Test
    void findByIdWithInvalidHexReturnsEmptyWithoutQueryingRepo() {
        Optional<PipelineEvent> result = adapter.findById("not-a-valid-hex");

        assertTrue(result.isEmpty());
        verifyNoInteractions(repository);
    }

    @Test
    void findByIdWithNullReturnsEmptyWithoutQueryingRepo() {
        Optional<PipelineEvent> result = adapter.findById(null);

        assertTrue(result.isEmpty());
        verifyNoInteractions(repository);
    }

    @Test
    void findByIdDelegatesToRepositoryAndMapsResult() {
        ObjectId id = new ObjectId();
        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineEvent();
        doc.setId(id);
        doc.setListener("gcs-upload");
        doc.setStage(org.poscompiler.liverflow.shared.persistence.model.PipelineStage.GCS_UPLOAD);
        doc.setMessageId("msg-x");

        when(repository.findById(id)).thenReturn(Optional.of(doc));

        Optional<PipelineEvent> result = adapter.findById(id.toHexString());

        assertTrue(result.isPresent());
        assertEquals(id.toHexString(), result.get().id());
        assertEquals("gcs-upload", result.get().listener());
        assertEquals(PipelineStage.GCS_UPLOAD, result.get().stage());
    }

    @Test
    void findByIdWithValidHexNotFoundReturnsEmpty() {
        ObjectId id = new ObjectId();
        when(repository.findById(id)).thenReturn(Optional.empty());

        Optional<PipelineEvent> result = adapter.findById(id.toHexString());

        assertTrue(result.isEmpty());
    }

    @Test
    void findByStageAndMessageIdDelegatesToRepositoryWithMappedStage() {
        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent doc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineEvent();
        doc.setId(new ObjectId());
        doc.setListener("gcs-upload");
        doc.setStage(org.poscompiler.liverflow.shared.persistence.model.PipelineStage.GCS_UPLOAD);
        doc.setMessageId("gcs-msg-1");

        when(repository.findByStageAndMessageId(
                org.poscompiler.liverflow.shared.persistence.model.PipelineStage.GCS_UPLOAD, "gcs-msg-1"))
                .thenReturn(Optional.of(doc));

        Optional<PipelineEvent> result =
                adapter.findByStageAndMessageId(PipelineStage.GCS_UPLOAD, "gcs-msg-1");

        assertTrue(result.isPresent());
        assertEquals(PipelineStage.GCS_UPLOAD, result.get().stage());
        assertEquals("gcs-msg-1", result.get().messageId());
    }

    @Test
    void findByStageAndMessageIdWithNullsReturnsEmptyWithoutQueryingRepo() {
        assertFalse(adapter.findByStageAndMessageId(null, "msg-1").isPresent());
        assertFalse(adapter.findByStageAndMessageId(PipelineStage.GCS_UPLOAD, null).isPresent());
        verifyNoInteractions(repository);
    }

    @Test
    void recordRepublishAtomicallySetsFieldsAndIncrementsRepublishCount() {
        ObjectId id = new ObjectId();
        Instant republishedAt = Instant.parse("2026-11-03T12:30:00Z");

        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent updatedDoc =
                new org.poscompiler.liverflow.shared.persistence.model.PipelineEvent();
        updatedDoc.setId(id);
        updatedDoc.setListener("orchestrator-prices-dlq");
        updatedDoc.setStage(org.poscompiler.liverflow.shared.persistence.model.PipelineStage.DLQ);
        updatedDoc.setMessageId("msg-dlq-1");
        updatedDoc.setRepublishedAt(republishedAt);
        updatedDoc.setRepublishedMessageId("msg-repub-99");
        updatedDoc.setRepublishCount(1);

        when(mongoTemplate.findAndModify(any(Query.class), any(Update.class),
                any(FindAndModifyOptions.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class)))
                .thenReturn(updatedDoc);

        Optional<PipelineEvent> result = adapter.recordRepublish(
                id.toHexString(), republishedAt, "msg-repub-99");

        assertTrue(result.isPresent());
        assertEquals(republishedAt, result.get().republishedAt());
        assertEquals("msg-repub-99", result.get().republishedMessageId());
        assertEquals(1, result.get().republishCount());

        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).findAndModify(any(Query.class), updateCaptor.capture(),
                any(FindAndModifyOptions.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class));

        Document updateObj = updateCaptor.getValue().getUpdateObject();
        Document set = (Document) updateObj.get("$set");
        Document inc = (Document) updateObj.get("$inc");
        assertNotNull(set);
        assertNotNull(inc);
        assertEquals(republishedAt, set.get("republishedAt"));
        assertEquals("msg-repub-99", set.get("republishedMessageId"));
        assertEquals(1, inc.get("republishCount"));
    }
}
