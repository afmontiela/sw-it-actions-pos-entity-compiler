package org.poscompiler.liverflow.ingestion.infra;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.bson.Document;
import org.bson.types.ObjectId;
import org.poscompiler.liverflow.shared.core.model.EntityStatusCount;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunCounter; // used by @Override typing + pathOf()
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionResult;
import org.poscompiler.liverflow.ingestion.infra.mapper.PipelineRunDocumentMapper;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import com.mongodb.client.result.UpdateResult;

/**
 * Mongo-backed implementation of {@link PipelineRunRepositoryPort}. Preserves byte-exact
 * the pre-Fase-3 Mongo wire shape of {@code PipelineRunService}'s run-related writes:
 * same {@code $setOnInsert}/{@code $set}/{@code $inc}/{@code $addToSet} composition, same
 * atomic {@code findAndModify} for the GCS backfill, same conditional {@code DISPATCHED →
 * IN_PROGRESS} promotion inside {@link #incrementCounter}.
 *
 * <p>All boundary translation (core {@link PipelineRun} ↔ document) delegates to
 * {@link PipelineRunDocumentMapper}; this adapter never touches field layout beyond the
 * Mongo DSL.
 */
@Component
public class MongoPipelineRunRepositoryAdapter implements PipelineRunRepositoryPort {

    /**
     * Counters seeded via {@code $setOnInsert} inside {@link #incrementCounter}. Mirrors
     * the pre-Fase-3 {@code PipelineRunService.COUNTER_FIELDS} list — intentionally
     * excludes {@code counters.expectedItems} (which is seeded by
     * {@link #upsertFromOrchestrator} via its own {@code $inc}).
     *
     * <p>Mongo rejects naming the same path in both {@code $setOnInsert} and {@code $inc}
     * (error 40), so the loop filters out the counter that is the current {@code $inc}
     * target.
     */
    private static final List<String> SEEDED_COUNTER_PATHS = List.of(
            "counters.parsed",
            "counters.responded",
            "counters.accepted",
            "counters.dlq");

    private final MongoTemplate mongoTemplate;
    private final PipelineRunDocumentMapper mapper;

    public MongoPipelineRunRepositoryAdapter(MongoTemplate mongoTemplate,
                                             PipelineRunDocumentMapper mapper) {
        this.mongoTemplate = mongoTemplate;
        this.mapper = mapper;
    }

    @Override
    public Optional<PipelineRun> findById(String correlationId) {
        if (correlationId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(
                        mongoTemplate.findById(correlationId,
                                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class))
                .map(mapper::toCore);
    }

    @Override
    public Optional<String> backfillUploadEventId(String gcsMessageId, String uploadEventId) {
        if (gcsMessageId == null || uploadEventId == null) {
            return Optional.empty();
        }
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun matched = mongoTemplate.findAndModify(
                Query.query(Criteria
                        .where("source.gcsMessageId").is(gcsMessageId)
                        .and("source.uploadEventId").is(null)),
                new Update().set("source.uploadEventId", new ObjectId(uploadEventId)),
                FindAndModifyOptions.options().returnNew(true),
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);
        return Optional.ofNullable(matched).map(
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun::getCorrelationId);
    }

    @Override
    public Optional<String> backfillUploadByBucketAndObjectId(
            String bucket, String objectId, String gcsMessageId, String uploadEventId) {
        if (bucket == null || bucket.isBlank()
                || objectId == null || objectId.isBlank()
                || uploadEventId == null) {
            return Optional.empty();
        }
        Update update = new Update().set("source.uploadEventId", new ObjectId(uploadEventId));
        if (gcsMessageId != null && !gcsMessageId.isBlank()) {
            update.set("source.gcsMessageId", gcsMessageId);
        }
        Query query = Query.query(Criteria
                .where("source.bucket").is(bucket)
                .and("source.objectId").is(objectId)
                .and("source.uploadEventId").is(null))
                .with(Sort.by(Sort.Direction.DESC, "dispatchedAt"));
        org.poscompiler.liverflow.shared.persistence.model.PipelineRun matched = mongoTemplate.findAndModify(
                query,
                update,
                FindAndModifyOptions.options().returnNew(true),
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);
        return Optional.ofNullable(matched).map(
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun::getCorrelationId);
    }

    @Override
    public boolean upsertFromOrchestratorControl(PipelineProjectionResult.OrchestratorControlResult result) {
        var docSource = mapper.toDocumentSource(result.source());
        var docControl = mapper.toDocumentControl(result.control());

        Query query = Query.query(Criteria.where("_id").is(result.correlationId()));
        Update update = new Update()
                .setOnInsert("_id", result.correlationId())
                .setOnInsert("counters.parsed", 0)
                .setOnInsert("counters.responded", 0)
                .setOnInsert("counters.accepted", 0)
                .setOnInsert("counters.dlq", 0)
                .set("entity", result.entity())
                .set("source", docSource)
                .set("control", docControl)
                .set("status", mapper.toDocumentStatus(result.nextStatus()))
                .set("uploadedAt", result.uploadedAt())
                .set("dispatchedAt", result.dispatchedAt())
                .set("lastEventAt", result.lastEventAt());

        if (result.expectedItemsSet() != null) {
            update.set("counters.expectedItems", result.expectedItemsSet());
        } else {
            update.setOnInsert("counters.expectedItems", 0);
        }
        if (result.nextStatus() == PipelineRunStatus.CONTROL_MISMATCH) {
            update.set("completedAt", result.lastEventAt());
        }

        UpdateResult updateResult = mongoTemplate.upsert(query, update,
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);
        return updateResult.getUpsertedId() != null;
    }

    @Override
    public boolean upsertFromOrchestrator(PipelineProjectionResult.OrchestratorResult result) {
        var docSource = mapper.toDocumentSource(result.source());
        // Projection always produces a non-null Chunk record (coreChunkFromPayload fills
        // all fields with possibly-null values); keep a defensive fallback so a future
        // null-returning projection path cannot push a stray null into chunks[].
        var docChunk = result.chunk() != null
                ? mapper.toDocumentChunk(result.chunk())
                : new org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Chunk();

        Query query = Query.query(Criteria.where("_id").is(result.correlationId()));
        Update update = new Update()
                .setOnInsert("_id", result.correlationId())
                .setOnInsert("counters.parsed", 0)
                .setOnInsert("counters.responded", 0)
                .setOnInsert("counters.accepted", 0)
                .setOnInsert("counters.dlq", 0)
                .set("entity", result.entity())
                .set("source", docSource)
                .set("status", mapper.toDocumentStatus(result.nextStatus()))
                .set("uploadedAt", result.uploadedAt())
                .set("dispatchedAt", result.dispatchedAt())
                .set("lastEventAt", result.lastEventAt())
                .addToSet("chunks", docChunk)
                .inc("counters.expectedItems", result.expectedItemsInc());

        UpdateResult updateResult = mongoTemplate.upsert(query, update,
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);
        return updateResult.getUpsertedId() != null;
    }

    @Override
    public void updateFromParserTelemetry(PipelineProjectionResult.ParserTelemetryResult result) {
        var docTelemetry = mapper.toDocumentParserTelemetry(result.parserTelemetry());
        Query query = Query.query(Criteria.where("_id").is(result.correlationId()));
        Update update = new Update()
                .setOnInsert("_id", result.correlationId())
                .setOnInsert("counters.expectedItems", 0)
                .setOnInsert("counters.parsed", 0)
                .setOnInsert("counters.responded", 0)
                .setOnInsert("counters.accepted", 0)
                .setOnInsert("counters.dlq", 0)
                .set("parserTelemetry", docTelemetry)
                .set("status", mapper.toDocumentStatus(result.nextStatus()))
                .set("lastEventAt", result.lastEventAt());
        if (result.entity() != null && !result.entity().isBlank()) {
            update.set("entity", result.entity());
        }
        if (result.nextStatus() == PipelineRunStatus.COMPLETED
                || result.nextStatus() == PipelineRunStatus.PARTIAL) {
            update.set("completedAt", result.lastEventAt());
        }
        mongoTemplate.upsert(query, update,
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);
    }

    @Override
    public void updateFromWorkerPersistence(PipelineProjectionResult.WorkerPersistenceResult result) {
        var docPersistence = mapper.toDocumentWorkerPersistence(result.workerPersistence());
        Query query = Query.query(Criteria.where("_id").is(result.correlationId()));
        Update update = new Update()
                .setOnInsert("_id", result.correlationId())
                .setOnInsert("counters.expectedItems", 0)
                .setOnInsert("counters.parsed", 0)
                .setOnInsert("counters.responded", 0)
                .setOnInsert("counters.accepted", 0)
                .setOnInsert("counters.dlq", 0)
                .set("workerPersistence", docPersistence)
                .set("status", mapper.toDocumentStatus(result.nextStatus()))
                .set("lastEventAt", result.lastEventAt());
        if (result.entity() != null && !result.entity().isBlank()) {
            update.set("entity", result.entity());
        }
        if (result.nextStatus() == PipelineRunStatus.COMPLETED
                || result.nextStatus() == PipelineRunStatus.PARTIAL) {
            update.set("completedAt", result.lastEventAt());
        }
        mongoTemplate.upsert(query, update,
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);
    }

    @Override
    public void incrementCounter(String correlationId, PipelineRunCounter counter, int delta,
                                 Instant lastEventAt) {
        incrementCounter(correlationId, counter, delta, lastEventAt, null);
    }

    @Override
    public void incrementCounter(String correlationId, PipelineRunCounter counter, int delta,
                                 Instant lastEventAt, String entityOnInsert) {
        String targetPath = pathOf(counter);
        Query query = Query.query(Criteria.where("_id").is(correlationId));
        Update update = new Update()
                .setOnInsert("_id", correlationId)
                .inc(targetPath, delta);
        if (entityOnInsert != null && !entityOnInsert.isBlank()) {
            update.setOnInsert("entity", entityOnInsert);
        }
        for (String seeded : SEEDED_COUNTER_PATHS) {
            if (!seeded.equals(targetPath)) {
                update.setOnInsert(seeded, 0);
            }
        }
        if (lastEventAt != null) {
            update.set("lastEventAt", lastEventAt);
        }
        mongoTemplate.upsert(query, update,
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);

        // Promote DISPATCHED → IN_PROGRESS the first time a parsed/responded counter moves.
        if (counter == PipelineRunCounter.PARSED || counter == PipelineRunCounter.RESPONDED) {
            mongoTemplate.updateFirst(
                    Query.query(Criteria.where("_id").is(correlationId)
                            .and("status").is(
                                    org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.DISPATCHED)),
                    new Update().set("status",
                            org.poscompiler.liverflow.shared.persistence.model.PipelineRun.Status.IN_PROGRESS),
                    org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);
        }
    }

    @Override
    public void updateStatus(String correlationId, PipelineRunStatus status, Instant completedAt) {
        mongoTemplate.updateFirst(
                Query.query(Criteria.where("_id").is(correlationId)),
                new Update()
                        .set("status", mapper.toDocumentStatus(status))
                        .set("completedAt", completedAt),
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);
    }

    @Override
    public PageOf<PipelineRun> findRuns(RunListCriteria criteria) {
        Query query = new Query();
        if (criteria.status() != null) {
            query.addCriteria(Criteria.where("status").is(mapper.toDocumentStatus(criteria.status())));
        }
        if (criteria.entity() != null) {
            query.addCriteria(Criteria.where("entity").is(criteria.entity()));
        }
        if (criteria.from() != null || criteria.to() != null) {
            Criteria range = Criteria.where("lastEventAt");
            if (criteria.from() != null) {
                range = range.gte(criteria.from());
            }
            if (criteria.to() != null) {
                range = range.lte(criteria.to());
            }
            query.addCriteria(range);
        }

        long total = mongoTemplate.count(query, org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class);

        query.with(Sort.by(Sort.Direction.DESC, "lastEventAt"))
                .skip((long) criteria.page() * criteria.pageSize())
                .limit(criteria.pageSize());

        List<PipelineRun> items = mongoTemplate
                .find(query, org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class).stream()
                .map(mapper::toCore)
                .toList();

        return new PageOf<>(items, total, criteria.page(), criteria.pageSize());
    }

    @Override
    public List<EntityStatusCount> countRunsByEntityAndStatus() {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.group("entity", "status").count().as("count"));
        AggregationResults<Document> results = mongoTemplate.aggregate(
                aggregation,
                org.poscompiler.liverflow.shared.persistence.model.PipelineRun.class,
                Document.class);
        if (results == null || results.getMappedResults() == null) {
            return List.of();
        }
        List<EntityStatusCount> counts = new ArrayList<>();
        for (Document doc : results.getMappedResults()) {
            String statusRaw = extractField(doc, "status");
            if (statusRaw == null) {
                continue;
            }
            PipelineRunStatus status;
            try {
                status = PipelineRunStatus.valueOf(statusRaw);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            String entity = extractField(doc, "entity");
            Number countNum = doc.get("count", Number.class);
            long count = countNum != null ? countNum.longValue() : 0L;
            if (count > 0) {
                counts.add(new EntityStatusCount(entity, status, count));
            }
        }
        return List.copyOf(counts);
    }

    private static String extractField(Document doc, String key) {
        Object direct = doc.get(key);
        if (direct != null) {
            return direct.toString();
        }
        Object idObj = doc.get("_id");
        if (idObj instanceof Document idDoc) {
            Object nested = idDoc.get(key);
            if (nested != null) {
                return nested.toString();
            }
        }
        return null;
    }

    /**
     * Translate the enum constant to the Mongo document path. The core enum is deliberately
     * ignorant of persistence; this adapter is the only place that knows the Mongo field
     * layout.
     */
    private static String pathOf(PipelineRunCounter counter) {
        return switch (counter) {
            case EXPECTED_ITEMS -> "counters.expectedItems";
            case PARSED -> "counters.parsed";
            case RESPONDED -> "counters.responded";
            case ACCEPTED -> "counters.accepted";
            case DLQ -> "counters.dlq";
        };
    }

}
