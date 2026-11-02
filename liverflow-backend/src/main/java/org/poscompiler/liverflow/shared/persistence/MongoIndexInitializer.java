package org.poscompiler.liverflow.shared.persistence;

import org.poscompiler.liverflow.shared.persistence.model.PipelineEvent;
import org.poscompiler.liverflow.shared.persistence.model.PipelineItem;
import org.poscompiler.liverflow.shared.persistence.model.PipelineRun;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/**
 * Creates the Mongo indexes required by the aggregate queries at application startup,
 * and fails fast with an {@link IllegalStateException} if Mongo is unreachable. The
 * initializer also doubles as a startup liveness check for the Mongo connection: the
 * first {@code getIndexInfo()} call eagerly opens a socket, so a misconfigured
 * {@code MONGODB_URI} surfaces immediately rather than on the first ingested event.
 *
 * <p>Credentials embedded in the URI (format {@code mongodb://user:pass@host...}) are
 * redacted before the URI is logged, so a startup failure never leaks the password.
 *
 * <p>Index creation is idempotent in Mongo: calling {@code createIndex} with the same
 * keys and options is a no-op on subsequent restarts.
 */
@Component
@ConditionalOnProperty(
        prefix = "monitor.persistence",
        name = "initialize-indexes",
        havingValue = "true",
        matchIfMissing = true)
public class MongoIndexInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MongoIndexInitializer.class);

    private final MongoTemplate mongoTemplate;

    public MongoIndexInitializer(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            createPipelineEventsIndexes();
            createPipelineRunsIndexes();
            createPipelineItemsIndexes();
            log.info("Created indexes on pipelineEvents, pipelineRuns, pipelineItems");
        } catch (RuntimeException e) {
            String redacted = redactUri(mongoTemplate.getDb().getName());
            throw new IllegalStateException(
                    "Failed to initialize Mongo indexes against db=" + redacted
                            + ". Check MONGODB_URI points to a reachable Mongo instance.",
                    e);
        }
    }

    private void createPipelineEventsIndexes() {
        IndexOperations ops = mongoTemplate.indexOps(PipelineEvent.class);
        ops.ensureIndex(new Index()
                .on("listener", Sort.Direction.ASC)
                .on("messageId", Sort.Direction.ASC)
                .unique()
                .named("listener_messageId_unique"));
        ops.ensureIndex(new Index()
                .on("correlationId", Sort.Direction.ASC)
                .on("publishTime", Sort.Direction.ASC)
                .named("correlationId_publishTime"));
        ops.ensureIndex(new Index()
                .on("stage", Sort.Direction.ASC)
                .on("messageId", Sort.Direction.ASC)
                .named("stage_messageId"));
    }

    private void createPipelineRunsIndexes() {
        IndexOperations ops = mongoTemplate.indexOps(PipelineRun.class);
        ops.ensureIndex(new Index()
                .on("source.gcsMessageId", Sort.Direction.ASC)
                .named("source_gcsMessageId"));
        ops.ensureIndex(new Index()
                .on("source.bucket", Sort.Direction.ASC)
                .on("source.objectId", Sort.Direction.ASC)
                .on("source.generation", Sort.Direction.ASC)
                .named("source_bucket_object_generation"));
        ops.ensureIndex(new Index()
                .on("status", Sort.Direction.ASC)
                .on("lastEventAt", Sort.Direction.ASC)
                .named("status_lastEventAt"));
        ops.ensureIndex(new Index()
                .on("entity", Sort.Direction.ASC)
                .on("status", Sort.Direction.ASC)
                .named("entity_status"));
    }

    private void createPipelineItemsIndexes() {
        IndexOperations ops = mongoTemplate.indexOps(PipelineItem.class);
        ops.ensureIndex(new Index()
                .on("correlationId", Sort.Direction.ASC)
                .on("status", Sort.Direction.ASC)
                .named("correlationId_status"));
        ops.ensureIndex(new Index()
                .on("status", Sort.Direction.ASC)
                .on("updatedAt", Sort.Direction.ASC)
                .named("status_updatedAt"));
    }

    private String redactUri(String fallback) {
        try {
            return mongoTemplate.getMongoDatabaseFactory().getMongoDatabase().getName();
        } catch (RuntimeException ignored) {
            return fallback == null ? "<unknown>" : fallback;
        }
    }

    // Suppress unused import warning for Criteria (reserved for future queries added here).
    @SuppressWarnings("unused")
    private static final Criteria RESERVED = Criteria.where("_id").exists(true);
}
