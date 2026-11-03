package org.poscompiler.liverflow.ingestion.infra;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort;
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
 * Mongo-backed implementation of {@link PipelineItemRepositoryPort}. Uses composite
 * {@code _id = "{correlationId}:{fileName}"} so repeated batch filenames across runs
 * (such as {@code price-batch-0-0.xml}) never overwrite earlier runs, while maintaining
 * backward-compatible lookup fallback for legacy documents where {@code _id == fileName}.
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
        var byExactId = mongoTemplate.findById(fileName,
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);
        if (byExactId != null) {
            return Optional.of(mapper.toCore(byExactId));
        }
        Query query = Query.query(Criteria.where("fileName").is(fileName))
                .with(Sort.by(Sort.Direction.DESC, "updatedAt"))
                .limit(1);
        var byFileName = mongoTemplate.findOne(query,
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);
        return Optional.ofNullable(byFileName).map(mapper::toCore);
    }

    @Override
    public Optional<PipelineItem> findByCorrelationIdAndFileName(String correlationId, String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        if (correlationId == null || correlationId.isBlank()) {
            return findById(fileName);
        }
        String compositeId = org.poscompiler.liverflow.shared.persistence.model.PipelineItem
                .composeId(correlationId, fileName);
        var byComposite = mongoTemplate.findById(compositeId,
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);
        if (byComposite != null) {
            return Optional.of(mapper.toCore(byComposite));
        }
        // Fallback for legacy runs where _id was fileName
        Query legacyQuery = Query.query(Criteria.where("_id").is(fileName)
                .and("correlationId").is(correlationId));
        var legacyDoc = mongoTemplate.findOne(legacyQuery,
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);
        return Optional.ofNullable(legacyDoc).map(mapper::toCore);
    }

    @Override
    public void upsertFromParserOutput(PipelineProjectionResult.ParserOutputResult result) {
        var docParsed = mapper.toDocumentParsed(result.parsed());
        String docId = org.poscompiler.liverflow.shared.persistence.model.PipelineItem
                .composeId(result.correlationId(), result.fileName());

        Query query = Query.query(Criteria.where("_id").is(docId));
        Update update = new Update()
                .setOnInsert("_id", docId)
                .setOnInsert("responses", new ArrayList<>())
                .setOnInsert("responseCount", 0)
                .set("fileName", result.fileName())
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
        String docId = org.poscompiler.liverflow.shared.persistence.model.PipelineItem
                .composeId(result.correlationId(), result.fileName());

        Query dedupQuery = Query.query(Criteria.where("_id").is(docId)
                .and("responses.messageId").ne(result.response().messageId()));
        Update addResponse = new Update()
                .setOnInsert("_id", docId)
                .set("fileName", result.fileName())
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
        Query query = Query.query(new Criteria().orOperator(
                Criteria.where("_id").is(fileName),
                Criteria.where("fileName").is(fileName)))
                .with(Sort.by(Sort.Direction.DESC, "updatedAt"));
        mongoTemplate.updateFirst(
                query,
                new Update().set("status", mapper.toDocumentStatus(status)),
                org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class);
    }

    @Override
    public void updateStatus(String correlationId, String fileName, PipelineItemStatus status) {
        if (correlationId == null || correlationId.isBlank()) {
            updateStatus(fileName, status);
            return;
        }
        String docId = org.poscompiler.liverflow.shared.persistence.model.PipelineItem
                .composeId(correlationId, fileName);
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(docId)),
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

        query.with(Sort.by(Sort.Direction.ASC, "fileName", "_id"))
                .skip((long) criteria.page() * criteria.pageSize())
                .limit(criteria.pageSize());

        List<PipelineItem> items = mongoTemplate
                .find(query, org.poscompiler.liverflow.shared.persistence.model.PipelineItem.class).stream()
                .map(mapper::toCore)
                .toList();

        return new PageOf<>(items, total, criteria.page(), criteria.pageSize());
    }

    @Override
    public boolean ensureFromPriceBatchSummary(PriceParserReadRepositoryPort.PriceBatchSummary batch) {
        if (batch == null || batch.correlationId() == null || batch.correlationId().isBlank()
                || batch.fileName() == null || batch.fileName().isBlank()) {
            return false;
        }
        Optional<PipelineItem> existing = findByCorrelationIdAndFileName(
                batch.correlationId(), batch.fileName());
        if (existing.isPresent() && existing.get().parsed() != null) {
            return false;
        }

        List<String> skus = batch.skus() != null ? batch.skus() : List.of();
        int skuCount = batch.skuCount() != null ? batch.skuCount() : skus.size();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("rootElement", "Batch");
        data.put("isBatch", true);
        data.put("itemElement", "productPrice");
        data.put("skuCount", skuCount);
        data.put("skus", skus);
        if (batch.batchKey() != null) {
            data.put("batchKey", batch.batchKey());
        }
        if (batch.filePath() != null) {
            data.put("filePath", batch.filePath());
        }
        if (batch.chunkIndex() != null) {
            data.put("chunkIndex", batch.chunkIndex());
        }

        Instant timestamp = batch.publishedAt() != null
                ? batch.publishedAt()
                : (batch.createdAt() != null ? batch.createdAt() : Instant.now());

        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                null,
                "prices",
                timestamp,
                data,
                null);

        PipelineItemStatus nextStatus = PipelineItemStatus.PARSED;
        if (existing.isPresent()) {
            PipelineItem item = existing.get();
            if (item.status() == PipelineItemStatus.ACCEPTED
                    || item.status() == PipelineItemStatus.REJECTED) {
                nextStatus = item.status();
            } else if (item.responses() != null && !item.responses().isEmpty()) {
                boolean anyAccepted = item.responses().stream()
                        .anyMatch(r -> r.acceptedCount() != null && r.acceptedCount() > 0);
                nextStatus = anyAccepted ? PipelineItemStatus.ACCEPTED : PipelineItemStatus.REJECTED;
            }
        }

        upsertFromParserOutput(new PipelineProjectionResult.ParserOutputResult(
                batch.fileName(),
                batch.correlationId(),
                "prices",
                parsed,
                nextStatus,
                timestamp));
        return true;
    }
}
