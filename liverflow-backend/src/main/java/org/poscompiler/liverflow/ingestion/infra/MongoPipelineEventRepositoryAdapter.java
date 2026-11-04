package org.poscompiler.liverflow.ingestion.infra;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.bson.types.ObjectId;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.out.PipelineEventRepositoryPort;
import org.poscompiler.liverflow.ingestion.infra.mapper.PipelineEventDocumentMapper;
import org.poscompiler.liverflow.shared.persistence.PipelineEventRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Mongo-backed implementation of {@link PipelineEventRepositoryPort}.
 */
@Component
public class MongoPipelineEventRepositoryAdapter implements PipelineEventRepositoryPort {

    private final MongoTemplate mongoTemplate;
    private final PipelineEventRepository repository;
    private final PipelineEventDocumentMapper mapper;

    public MongoPipelineEventRepositoryAdapter(MongoTemplate mongoTemplate,
                                               PipelineEventRepository repository,
                                               PipelineEventDocumentMapper mapper) {
        this.mongoTemplate = mongoTemplate;
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public PipelineEvent append(PipelineEvent event) {
        org.poscompiler.liverflow.shared.persistence.model.PipelineStage docStage = mapper.toDocumentStage(event.stage());

        Query query = Query.query(Criteria
                .where("listener").is(event.listener())
                .and("messageId").is(event.messageId()));

        Update update = new Update()
                .setOnInsert("listener", event.listener())
                .setOnInsert("stage", docStage)
                .setOnInsert("messageId", event.messageId())
                .setOnInsert("correlationId", event.correlationId())
                .setOnInsert("fileName", event.fileName())
                .setOnInsert("moduleName", event.moduleName())
                .setOnInsert("attributes", event.attributes())
                .setOnInsert("payloadRaw", event.payloadRaw())
                .setOnInsert("publishTime", event.publishTime())
                .setOnInsert("receivedAt", event.receivedAt());

        FindAndModifyOptions options = FindAndModifyOptions.options()
                .upsert(true)
                .returnNew(true);

        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent persisted =
                mongoTemplate.findAndModify(query, update, options,
                        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class);
        return mapper.toCore(persisted);
    }

    @Override
    public Optional<PipelineEvent> findById(String id) {
        if (id == null || !ObjectId.isValid(id)) {
            return Optional.empty();
        }
        return repository.findById(new ObjectId(id)).map(mapper::toCore);
    }

    @Override
    public Optional<PipelineEvent> findByStageAndMessageId(PipelineStage stage, String messageId) {
        if (stage == null || messageId == null) {
            return Optional.empty();
        }
        return repository.findByStageAndMessageId(mapper.toDocumentStage(stage), messageId)
                .map(mapper::toCore);
    }

    @Override
    public Optional<PipelineEvent> findLatestGcsUploadByBucketAndObjectId(String bucket, String objectId) {
        if (bucket == null || bucket.isBlank() || objectId == null || objectId.isBlank()) {
            return Optional.empty();
        }
        Query query = Query.query(Criteria
                .where("stage").is(mapper.toDocumentStage(PipelineStage.GCS_UPLOAD))
                .and("attributes.bucketId").is(bucket)
                .and("attributes.objectId").is(objectId))
                .with(Sort.by(Sort.Direction.DESC, "publishTime"))
                .limit(1);
        var found = mongoTemplate.findOne(query,
                org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class);
        return Optional.ofNullable(found).map(mapper::toCore);
    }

    @Override
    public Optional<PipelineEvent> recordRepublish(String id, Instant republishedAt, String republishedMessageId) {
        if (id == null || !ObjectId.isValid(id)) {
            return Optional.empty();
        }
        Query query = Query.query(Criteria.where("_id").is(new ObjectId(id)));
        Update update = new Update()
                .set("republishedAt", republishedAt)
                .set("republishedMessageId", republishedMessageId)
                .inc("republishCount", 1);
        FindAndModifyOptions options = FindAndModifyOptions.options().returnNew(true);

        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent updated =
                mongoTemplate.findAndModify(query, update, options,
                        org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class);
        return Optional.ofNullable(updated).map(mapper::toCore);
    }

    @Override
    public PageOf<PipelineEvent> findEvents(EventListCriteria criteria) {
        Query query = new Query();
        if (criteria.correlationId() != null) {
            query.addCriteria(Criteria.where("correlationId").is(criteria.correlationId()));
        }
        if (criteria.listener() != null) {
            query.addCriteria(Criteria.where("listener").is(criteria.listener()));
        }
        if (criteria.stage() != null) {
            query.addCriteria(Criteria.where("stage").is(mapper.toDocumentStage(criteria.stage())));
        }
        if (criteria.from() != null || criteria.to() != null) {
            Criteria range = Criteria.where("publishTime");
            if (criteria.from() != null) {
                range = range.gte(criteria.from());
            }
            if (criteria.to() != null) {
                range = range.lte(criteria.to());
            }
            query.addCriteria(range);
        }

        long total = mongoTemplate.count(query, org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class);

        query.with(Sort.by(Sort.Direction.ASC, "publishTime"))
                .skip((long) criteria.page() * criteria.pageSize())
                .limit(criteria.pageSize());

        List<PipelineEvent> items = mongoTemplate
                .find(query, org.poscompiler.liverflow.shared.persistence.model.PipelineEvent.class).stream()
                .map(mapper::toCore)
                .toList();

        return new PageOf<>(items, total, criteria.page(), criteria.pageSize());
    }
}
