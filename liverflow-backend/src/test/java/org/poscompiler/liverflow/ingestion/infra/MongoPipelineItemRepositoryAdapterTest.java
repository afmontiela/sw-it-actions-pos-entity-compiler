package org.poscompiler.liverflow.ingestion.infra;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.bson.BsonInt32;
import org.bson.BsonValue;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;
import org.poscompiler.liverflow.ingestion.infra.mapper.PipelineItemDocumentMapper;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import com.mongodb.client.result.UpdateResult;

/**
 * Unit tests for {@link MongoPipelineItemRepositoryAdapter}. Uses Mockito for
 * {@link MongoTemplate}; the mapper is used real ({@link PipelineItemDocumentMapper} is a
 * stateless component). End-to-end response dedup and status transitions against a real
 * Mongo are exercised by {@code PipelineMongoIntegrationTest}.
 */
class MongoPipelineItemRepositoryAdapterTest {

    private MongoTemplate mongoTemplate;
    private PipelineItemDocumentMapper mapper;
    private MongoPipelineItemRepositoryAdapter adapter;

    @BeforeEach
    void setUp() {
        mongoTemplate = mock(MongoTemplate.class);
        mapper = new PipelineItemDocumentMapper();
        adapter = new MongoPipelineItemRepositoryAdapter(mongoTemplate, mapper);
    }

    // -- findById --------------------------------------------------------------------

    @Test
    void findByIdWithNullReturnsEmpty() {
        assertTrue(adapter.findById(null).isEmpty());
        verifyNoInteractions(mongoTemplate);
    }

    @Test
    void findByIdDelegatesAndMaps() {
        var doc = new org.poscompiler.liverflow.shared.persistence.model.PipelineItem();
        doc.setFileName("file-1.xml");
        doc.setStatus(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Status.ACCEPTED);
        when(mongoTemplate.findById("file-1.xml",
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class))
                .thenReturn(doc);

        Optional<PipelineItem> result = adapter.findById("file-1.xml");

        assertTrue(result.isPresent());
        assertEquals("file-1.xml", result.get().fileName());
        assertEquals(PipelineItemStatus.ACCEPTED, result.get().status());
    }

    @Test
    void findByIdNotFoundReturnsEmpty() {
        when(mongoTemplate.findById(any(), eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class)))
                .thenReturn(null);

        assertTrue(adapter.findById("missing.xml").isEmpty());
    }

    @Test
    void findByCorrelationIdAndFileNameDelegatesWithCompositeId() {
        var doc = new org.poscompiler.liverflow.shared.persistence.model.PipelineItem();
        doc.setId("cid-1:price-batch-0-0.xml");
        doc.setFileName("price-batch-0-0.xml");
        doc.setCorrelationId("cid-1");
        doc.setStatus(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Status.ACCEPTED);
        when(mongoTemplate.findById("cid-1:price-batch-0-0.xml",
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class))
                .thenReturn(doc);

        Optional<PipelineItem> result = adapter.findByCorrelationIdAndFileName("cid-1", "price-batch-0-0.xml");

        assertTrue(result.isPresent());
        assertEquals("price-batch-0-0.xml", result.get().fileName());
        assertEquals("cid-1", result.get().correlationId());
        assertEquals(PipelineItemStatus.ACCEPTED, result.get().status());
    }

    // -- upsertFromParserOutput ------------------------------------------------------

    @Test
    void upsertFromParserOutputBuildsExpectedUpdate() {
        PipelineProjectionResult.ParserOutputResult result = sampleParserOutput();

        UpdateResult r = mock(UpdateResult.class);
        when(mongoTemplate.upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class)))
                .thenReturn(r);

        adapter.upsertFromParserOutput(result);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).upsert(queryCaptor.capture(), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class));

        assertEquals("cid-1:file-p.xml", queryCaptor.getValue().getQueryObject().get("_id"));

        Document update = updateCaptor.getValue().getUpdateObject();
        Document setOnInsert = (Document) update.get("$setOnInsert");
        assertEquals("cid-1:file-p.xml", setOnInsert.get("_id"));
        assertNotNull(setOnInsert.get("responses"));
        assertEquals(0, setOnInsert.get("responseCount"));

        Document set = (Document) update.get("$set");
        assertEquals("file-p.xml", set.get("fileName"));
        assertEquals("cid-1", set.get("correlationId"));
        assertEquals("exchangeRate", set.get("entity"));
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Status.PARSED,
                set.get("status"));
        assertEquals(Instant.parse("2026-10-16T12:00:00Z"), set.get("updatedAt"));
        assertNotNull(set.get("parsed"));
    }

    // -- appendResponseIfAbsent ------------------------------------------------------

    @Test
    void appendResponseWithNewMessageIdReturnsTrue() {
        PipelineProjectionResult.MessagingResponseResult result = sampleResponseResult("resp-1");

        BsonValue upsertedId = new BsonInt32(1);
        UpdateResult r = mock(UpdateResult.class);
        when(r.getUpsertedId()).thenReturn(upsertedId);
        when(r.getModifiedCount()).thenReturn(0L);
        when(mongoTemplate.upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class)))
                .thenReturn(r);

        assertTrue(adapter.appendResponseIfAbsent(result));
    }

    @Test
    void appendResponseThatModifiedCountReturnsTrue() {
        PipelineProjectionResult.MessagingResponseResult result = sampleResponseResult("resp-1");

        UpdateResult r = mock(UpdateResult.class);
        when(r.getUpsertedId()).thenReturn(null);
        when(r.getModifiedCount()).thenReturn(1L);
        when(mongoTemplate.upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class)))
                .thenReturn(r);

        assertTrue(adapter.appendResponseIfAbsent(result));
    }

    @Test
    void appendResponseThatHitDedupReturnsFalse() {
        PipelineProjectionResult.MessagingResponseResult result = sampleResponseResult("resp-1");

        UpdateResult r = mock(UpdateResult.class);
        when(r.getUpsertedId()).thenReturn(null);
        when(r.getModifiedCount()).thenReturn(0L);
        when(mongoTemplate.upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class)))
                .thenReturn(r);

        assertFalse(adapter.appendResponseIfAbsent(result));
    }

    @Test
    void appendResponseBuildsDedupFilterAndUpdate() {
        PipelineProjectionResult.MessagingResponseResult result = sampleResponseResult("resp-xyz");

        UpdateResult r = mock(UpdateResult.class);
        when(mongoTemplate.upsert(any(Query.class), any(Update.class),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class)))
                .thenReturn(r);

        adapter.appendResponseIfAbsent(result);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).upsert(queryCaptor.capture(), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class));

        Document queryDoc = queryCaptor.getValue().getQueryObject();
        assertEquals("cid-r:file-r.xml", queryDoc.get("_id"));
        Document responsesMessageIdFilter = (Document) queryDoc.get("responses.messageId");
        assertNotNull(responsesMessageIdFilter);
        assertEquals("resp-xyz", responsesMessageIdFilter.get("$ne"));

        Document update = updateCaptor.getValue().getUpdateObject();
        Document setOnInsert = (Document) update.get("$setOnInsert");
        assertEquals("cid-r:file-r.xml", setOnInsert.get("_id"));

        Document push = (Document) update.get("$push");
        assertNotNull(push.get("responses"));

        Document inc = (Document) update.get("$inc");
        assertEquals(1, inc.get("responseCount"));

        Document set = (Document) update.get("$set");
        assertEquals("file-r.xml", set.get("fileName"));
        assertEquals("cid-r", set.get("correlationId"));
        assertEquals(Instant.parse("2026-10-16T12:00:01Z"), set.get("updatedAt"));
    }

    // -- updateStatus ----------------------------------------------------------------

    @Test
    void updateStatusDelegatesWithMappedEnum() {
        adapter.updateStatus("cid-s", "file-s.xml", PipelineItemStatus.REJECTED);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).updateFirst(queryCaptor.capture(), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class));

        assertEquals("cid-s:file-s.xml", queryCaptor.getValue().getQueryObject().get("_id"));

        Document set = (Document) updateCaptor.getValue().getUpdateObject().get("$set");
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Status.REJECTED,
                set.get("status"));
    }

    @Test
    void updateStatusByFileNameMatchesOrCriteria() {
        adapter.updateStatus("file-s.xml", PipelineItemStatus.REJECTED);

        ArgumentCaptor<Query> queryCaptor = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> updateCaptor = ArgumentCaptor.forClass(Update.class);
        verify(mongoTemplate).updateFirst(queryCaptor.capture(), updateCaptor.capture(),
                eq(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class));

        assertNotNull(queryCaptor.getValue().getQueryObject().get("$or"));

        Document set = (Document) updateCaptor.getValue().getUpdateObject().get("$set");
        assertEquals(org.poscompiler.liverflow.shared.persistence.model.PipelineItem.Status.REJECTED,
                set.get("status"));
    }

    // -- Helpers ---------------------------------------------------------------------

    private PipelineProjectionResult.ParserOutputResult sampleParserOutput() {
        return new PipelineProjectionResult.ParserOutputResult(
                "file-p.xml",
                "cid-1",
                "exchangeRate",
                new PipelineItem.Parsed(
                        "msg-p", "exchangeRate", Instant.parse("2026-10-16T12:00:00Z"),
                        Map.of("fromCurrencyId", "USD"), new ObjectId().toHexString()),
                PipelineItemStatus.PARSED,
                Instant.parse("2026-10-16T12:00:00Z"));
    }

    private PipelineProjectionResult.MessagingResponseResult sampleResponseResult(String responseMessageId) {
        PipelineItem.Response resp = new PipelineItem.Response(
                responseMessageId, Instant.parse("2026-10-16T12:00:01Z"), 1,
                new ObjectId().toHexString());
        return new PipelineProjectionResult.MessagingResponseResult(
                "file-r.xml",
                resp,
                "cid-r",
                Instant.parse("2026-10-16T12:00:01Z"),
                new PipelineProjectionResult.MessagingResponseResult.IfResponseAdded(
                        1, 1, true, Instant.parse("2026-10-16T12:00:01Z")),
                true);
    }

    // Silence unused-import warning (List is used indirectly via mapper internals/tests).
    @SuppressWarnings("unused")
    private static final List<?> KEEP_IMPORT = List.of();
}
