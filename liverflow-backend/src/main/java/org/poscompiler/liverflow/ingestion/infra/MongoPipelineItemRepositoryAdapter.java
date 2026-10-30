package org.poscompiler.liverflow.ingestion.infra;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;
import org.poscompiler.liverflow.ingestion.infra.mapper.PipelineItemDocumentMapper;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import com.mongodb.client.result.UpdateResult;

/**
 * Mongo-backed implementation of {@link PipelineItemRepositoryPort}. Preserves byte-exact
 * the pre-Fase-3 Mongo wire shape of {@code PipelineRunService}'s item-related writes:
 * same {@code $setOnInsert}/{@code $set}/{@code $push}/{@code $inc} composition, same
 * dedup predicate on {@code responses.messageId}, same guard on {@code getUpsertedId() !=
 * null || getModifiedCount() > 0} to detect whether the push actually mutated state.
 *
 * <p>All boundary translation (core {@link PipelineItem} ↔ document) delegates to
 * {@link PipelineItemDocumentMapper}; this adapter never touches field layout beyond the
 * Mongo DSL.
 */
@Component
public class MongoPipelineItemRepositoryAdapter implements PipelineItemRepositoryPort {

    private final MongoTemplate mongoTemplate;
    private final PipelineItemDocumentMapper mapper;

    public MongoPipelineItemRepositoryAdapter(MongoTemplate mongoTemplate,
                                              PipelineItemDocumentMapper mapper) {
        this.mongoTemplate = mongoTemplate;
        this.mapper = mapper;
    }

    @Override
    public Optional<PipelineItem> findById(String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(
                        mongoTemplate.findById(fileName,
                                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class))
                .map(mapper::toCore);
    }

    @Override
    public void upsertFromParserOutput(PipelineProjectionResult.ParserOutputResult result) {
        var docParsed = mapper.toDocumentParsed(result.parsed());

        Query query = Query.query(Criteria.where("_id").is(result.fileName()));
        Update update = new Update()
                .setOnInsert("_id", result.fileName())
                .setOnInsert("responses", new ArrayList<>())
                .setOnInsert("responseCount", 0)
                .set("correlationId", result.correlationId())
                .set("entity", result.entity())
                .set("parsed", docParsed)
                .set("status", mapper.toDocumentStatus(result.nextItemStatus()))
                .set("updatedAt", result.updatedAt());

        mongoTemplate.upsert(query, update,
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);
    }

    @Override
    public boolean appendResponseIfAbsent(PipelineProjectionResult.MessagingResponseResult result) {
        var docResponse = mapper.toDocumentResponse(result.response());

        // Dedup push: only insert the response if an entry with the same messageId is
        // not already present. Pub/Sub re-deliveries hit a doc that already has the
        // messageId, so the predicate misses the existing doc; the upsert then neither
        // inserts nor modifies, and getUpsertedId()==null && getModifiedCount()==0.
        Query dedupQuery = Query.query(Criteria.where("_id").is(result.fileName())
                .and("responses.messageId").ne(result.response().messageId()));
        Update addResponse = new Update()
                .setOnInsert("_id", result.fileName())
                .push("responses", docResponse)
                .inc("responseCount", 1)
                .set("correlationId", result.correlationId())
                .set("updatedAt", result.updatedAt());

        UpdateResult pushResult = mongoTemplate.upsert(dedupQuery, addResponse,
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);
        return pushResult.getUpsertedId() != null || pushResult.getModifiedCount() > 0;
    }

    @Override
    public void updateStatus(String fileName, PipelineItemStatus status) {
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(fileName)),
                new Update().set("status", mapper.toDocumentStatus(status)),
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);
    }

    @Override
    public PageOf<PipelineItem> findItemsByRun(String correlationId, ItemListCriteria criteria) {
        Query query = new Query(Criteria.where("correlationId").is(correlationId));
        if (criteria.status() != null) {
            query.addCriteria(Criteria.where("status").is(mapper.toDocumentStatus(criteria.status())));
        }

        long total = mongoTemplate.count(query, org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);

        query.with(Sort.by(Sort.Direction.ASC, "fileName"))
                .skip((long) criteria.page() * criteria.pageSize())
                .limit(criteria.pageSize());

        List<PipelineItem> items = mongoTemplate
                .find(query, org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class).stream()
                .map(mapper::toCore)
                .toList();

        return new PageOf<>(items, total, criteria.page(), criteria.pageSize());
    }
}
