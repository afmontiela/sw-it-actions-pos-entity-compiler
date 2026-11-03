package org.poscompiler.liverflow.shared.persistence;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.poscompiler.liverflow.shared.MonitorPricesProperties;
import org.poscompiler.liverflow.shared.persistence.model.PipelineEvent;
import org.poscompiler.liverflow.shared.persistence.model.PipelineItem;
import org.poscompiler.liverflow.shared.persistence.model.PipelineRun;
import org.poscompiler.liverflow.shared.persistence.model.PipelineStage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

/**
 * Creates the Mongo indexes required by the aggregate queries at application startup,
 * and fails fast with an {@link IllegalStateException} if Mongo is unreachable.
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
    private final MonitorPricesProperties pricesProperties;

    @Autowired
    public MongoIndexInitializer(MongoTemplate mongoTemplate, MonitorPricesProperties pricesProperties) {
        this.mongoTemplate = mongoTemplate;
        this.pricesProperties = pricesProperties != null ? pricesProperties : new MonitorPricesProperties();
    }

    public MongoIndexInitializer(MongoTemplate mongoTemplate) {
        this(mongoTemplate, new MonitorPricesProperties());
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            createPipelineEventsIndexes();
            createPipelineRunsIndexes();
            createPipelineItemsIndexes();
            createPriceParserIndexes();
            repairOrphanedOrchestratorEvents();
            repairEnvelopeMessagingResponses();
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
        ops.ensureIndex(new Index()
                .on("correlationId", Sort.Direction.ASC)
                .on("fileName", Sort.Direction.ASC)
                .named("correlationId_fileName"));
        ops.ensureIndex(new Index()
                .on("fileName", Sort.Direction.ASC)
                .named("fileName_idx"));
    }

    private void createPriceParserIndexes() {
        IndexOperations batchOps = mongoTemplate.indexOps(pricesProperties.getBatchesCollection());
        batchOps.ensureIndex(new Index()
                .on("correlationId", Sort.Direction.ASC)
                .on("enactorFileName", Sort.Direction.ASC)
                .named("correlationId_enactorFileName"));

        IndexOperations itemOps = mongoTemplate.indexOps(pricesProperties.getItemsCollection());
        itemOps.ensureIndex(new Index()
                .on("sku", Sort.Direction.ASC)
                .named("sku_idx"));
    }

    /**
     * Repairs any {@code ORCHESTRATOR} events in {@code pipelineEvents} that were stored
     * with {@code correlationId == null} when the correlationId was embedded in the JSON
     * payload rather than in Pub/Sub attributes, and ensures their corresponding
     * {@code PipelineRun} document exists in {@code pipelineRuns}.
     */
    private void repairOrphanedOrchestratorEvents() {
        ObjectMapper mapper = new ObjectMapper();
        Query orphanQuery = Query.query(Criteria
                .where("stage").is(PipelineStage.ORCHESTRATOR)
                .and("correlationId").is(null)
                .and("payloadRaw").ne(null));
        List<PipelineEvent> orphans = mongoTemplate.find(orphanQuery, PipelineEvent.class);
        for (PipelineEvent event : orphans) {
            try {
                JsonNode root = mapper.readTree(event.getPayloadRaw());
                if (!root.isObject()) {
                    continue;
                }
                JsonNode corrNode = root.get("correlationId");
                if (corrNode == null || !corrNode.isTextual() || corrNode.asText().isBlank()) {
                    continue;
                }
                String correlationId = corrNode.asText().trim();

                mongoTemplate.updateFirst(
                        Query.query(Criteria.where("_id").is(event.getId())),
                        new Update().set("correlationId", correlationId),
                        PipelineEvent.class);

                String filePath = root.hasNonNull("filePath") ? root.get("filePath").asText() : null;
                String bucket = null;
                String objectId = null;
                if (filePath != null && filePath.startsWith("gs://")) {
                    String withoutScheme = filePath.substring("gs://".length());
                    int slash = withoutScheme.indexOf('/');
                    if (slash > 0) {
                        bucket = withoutScheme.substring(0, slash);
                        objectId = withoutScheme.substring(slash + 1);
                    }
                }
                String entity = null;
                if (objectId != null && !objectId.isBlank()) {
                    int slash = objectId.indexOf('/');
                    entity = slash > 0 ? objectId.substring(0, slash) : objectId;
                } else if (event.getListener() != null && event.getListener().startsWith("orchestrator-")) {
                    entity = event.getListener().substring("orchestrator-".length());
                }

                PipelineRun.Source source = new PipelineRun.Source();
                source.setBucket(bucket);
                source.setObjectId(objectId);
                source.setOrchestratorEventId(event.getId());

                Instant uploadedAt = event.getPublishTime();
                if (bucket != null && objectId != null) {
                    Query gcsQuery = Query.query(Criteria
                            .where("stage").is(PipelineStage.GCS_UPLOAD)
                            .and("attributes.bucketId").is(bucket)
                            .and("attributes.objectId").is(objectId))
                            .with(Sort.by(Sort.Direction.DESC, "publishTime"))
                            .limit(1);
                    PipelineEvent gcsEvent = mongoTemplate.findOne(gcsQuery, PipelineEvent.class);
                    if (gcsEvent != null) {
                        source.setUploadEventId(gcsEvent.getId());
                        source.setGcsMessageId(gcsEvent.getMessageId());
                        if (gcsEvent.getAttributes() != null) {
                            source.setGeneration(gcsEvent.getAttributes().get("objectGeneration"));
                        }
                        if (gcsEvent.getPublishTime() != null) {
                            uploadedAt = gcsEvent.getPublishTime();
                        }
                        if (gcsEvent.getPayloadRaw() != null) {
                            try {
                                JsonNode gcsRoot = mapper.readTree(gcsEvent.getPayloadRaw());
                                if (gcsRoot.hasNonNull("size")) {
                                    source.setSize(Long.parseLong(gcsRoot.get("size").asText().trim()));
                                }
                                if (gcsRoot.hasNonNull("md5Hash")) {
                                    source.setMd5Hash(gcsRoot.get("md5Hash").asText());
                                }
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }

                Integer startLine = root.hasNonNull("startLine") ? root.get("startLine").asInt() : null;
                Integer endLine = root.hasNonNull("endLine") ? root.get("endLine").asInt() : null;
                Integer chunkIndex = root.hasNonNull("chunkIndex") ? root.get("chunkIndex").asInt() : null;
                Integer totalChunkCount = root.hasNonNull("totalChunkCount") ? root.get("totalChunkCount").asInt() : null;
                int expectedItems = (startLine != null && endLine != null && endLine >= startLine)
                        ? (endLine - startLine + 1)
                        : 0;

                PipelineRun.Chunk chunk = new PipelineRun.Chunk();
                chunk.setChunkIndex(chunkIndex);
                chunk.setTotalChunkCount(totalChunkCount);
                chunk.setStartLine(startLine);
                chunk.setEndLine(endLine);
                chunk.setFilePath(filePath);
                chunk.setMessageId(event.getMessageId());

                if (mongoTemplate.findById(correlationId, PipelineRun.class) == null) {
                    Update runUpdate = new Update()
                            .setOnInsert("_id", correlationId)
                            .setOnInsert("counters.parsed", 0)
                            .setOnInsert("counters.responded", 0)
                            .setOnInsert("counters.accepted", 0)
                            .set("entity", entity)
                            .set("source", source)
                            .set("status", PipelineRun.Status.DISPATCHED)
                            .set("uploadedAt", uploadedAt)
                            .set("dispatchedAt", event.getPublishTime())
                            .set("lastEventAt", event.getPublishTime())
                            .addToSet("chunks", chunk)
                            .inc("counters.expectedItems", expectedItems);
                    mongoTemplate.upsert(
                            Query.query(Criteria.where("_id").is(correlationId)),
                            runUpdate,
                            PipelineRun.class);
                    log.info("Repaired orphaned orchestrator event messageId={} into pipelineRun correlationId={}",
                            event.getMessageId(), correlationId);
                }
            } catch (Exception e) {
                log.warn("Could not repair orphaned orchestrator event messageId={}: {}",
                        event.getMessageId(), e.getMessage());
            }
        }
    }

    /**
     * Repairs any {@code WORKER_MESSAGING_RESPONSE} events whose {@code payloadRaw} is a JSON
     * envelope object containing {@code responseBody} with {@code acceptedCount > 0}, where
     * the corresponding {@link PipelineItem} and {@link PipelineRun} recorded {@code acceptedCount = 0}
     * and {@code REJECTED} / {@code PARTIAL}.
     */
    private void repairEnvelopeMessagingResponses() {
        ObjectMapper mapper = new ObjectMapper();
        Query respQuery = Query.query(Criteria
                .where("stage").is(PipelineStage.WORKER_MESSAGING_RESPONSE)
                .and("payloadRaw").ne(null));
        List<PipelineEvent> events = mongoTemplate.find(respQuery, PipelineEvent.class);
        for (PipelineEvent event : events) {
            try {
                JsonNode root = mapper.readTree(event.getPayloadRaw());
                if (root == null || !root.isObject()) {
                    continue;
                }
                int acceptedCount = extractAcceptedFromNode(mapper, root);
                if (acceptedCount <= 0) {
                    continue;
                }
                String correlationId = event.getCorrelationId();
                if ((correlationId == null || correlationId.isBlank()) && root.hasNonNull("correlationId")) {
                    correlationId = root.get("correlationId").asText().trim();
                }
                String fileName = event.getFileName();
                if ((fileName == null || fileName.isBlank()) && root.hasNonNull("fileName")) {
                    fileName = root.get("fileName").asText().trim();
                }
                if (fileName == null || fileName.isBlank()) {
                    continue;
                }
                String itemId = PipelineItem.composeId(correlationId, fileName);
                PipelineItem item = mongoTemplate.findById(itemId, PipelineItem.class);
                if (item == null && correlationId != null) {
                    item = mongoTemplate.findById(fileName, PipelineItem.class);
                }
                if (item == null || item.getResponses() == null) {
                    continue;
                }
                boolean updatedResponse = false;
                int deltaAccepted = 0;
                for (PipelineItem.Response resp : item.getResponses()) {
                    if (resp != null
                            && event.getMessageId() != null
                            && event.getMessageId().equals(resp.getMessageId())
                            && (resp.getAcceptedCount() == null || resp.getAcceptedCount() == 0)) {
                        resp.setAcceptedCount(acceptedCount);
                        updatedResponse = true;
                        deltaAccepted += acceptedCount;
                    }
                }
                if (!updatedResponse) {
                    continue;
                }
                PipelineItem.Status newItemStatus = item.getParsed() == null
                        ? PipelineItem.Status.PARSED_PENDING
                        : PipelineItem.Status.ACCEPTED;
                mongoTemplate.updateFirst(
                        Query.query(Criteria.where("_id").is(item.getId())),
                        new Update()
                                .set("responses", item.getResponses())
                                .set("status", newItemStatus),
                        PipelineItem.class);

                if (correlationId != null && !correlationId.isBlank() && deltaAccepted > 0) {
                    PipelineRun run = mongoTemplate.findById(correlationId, PipelineRun.class);
                    if (run != null && run.getCounters() != null) {
                        int currentAccepted = run.getCounters().getAccepted() == null ? 0 : run.getCounters().getAccepted();
                        int newAccepted = currentAccepted + deltaAccepted;
                        int parsed = run.getCounters().getParsed() == null ? 0 : run.getCounters().getParsed();
                        int responded = run.getCounters().getResponded() == null ? 0 : run.getCounters().getResponded();
                        int expected = run.getCounters().getExpectedItems() == null ? 0 : run.getCounters().getExpectedItems();
                        boolean isBatch = "prices".equalsIgnoreCase(run.getEntity())
                                || "productPrice".equalsIgnoreCase(run.getEntity());
                        Update runUpdate = new Update().inc("counters.accepted", deltaAccepted);
                        if (isBatch && parsed > 0 && responded >= parsed && newAccepted >= parsed) {
                            runUpdate.set("status", PipelineRun.Status.COMPLETED);
                        } else if (!isBatch && expected > 0 && responded >= expected && newAccepted >= expected) {
                            runUpdate.set("status", PipelineRun.Status.COMPLETED);
                        }
                        mongoTemplate.updateFirst(
                                Query.query(Criteria.where("_id").is(correlationId)),
                                runUpdate,
                                PipelineRun.class);
                    }
                }
                log.info("Repaired envelope messaging response messageId={} item={} acceptedCount={}",
                        event.getMessageId(), item.getId(), acceptedCount);
            } catch (Exception e) {
                log.warn("Could not repair messaging response event messageId={}: {}",
                        event.getMessageId(), e.getMessage());
            }
        }
    }

    private int extractAcceptedFromNode(ObjectMapper mapper, JsonNode node) {
        if (node == null) {
            return 0;
        }
        if (node.isArray()) {
            int total = 0;
            for (JsonNode child : node) {
                JsonNode accepted = child.get("acceptedCount");
                if (accepted != null && accepted.canConvertToInt()) {
                    total += accepted.asInt();
                }
            }
            return total;
        }
        if (node.isObject()) {
            JsonNode direct = node.get("acceptedCount");
            if (direct != null && direct.canConvertToInt()) {
                return direct.asInt();
            }
            JsonNode responseBody = node.get("responseBody");
            if (responseBody != null) {
                if (responseBody.isTextual()) {
                    try {
                        return extractAcceptedFromNode(mapper, mapper.readTree(responseBody.asText()));
                    } catch (Exception ignored) {
                        return 0;
                    }
                }
                if (responseBody.isArray() || responseBody.isObject()) {
                    return extractAcceptedFromNode(mapper, responseBody);
                }
            }
        }
        return 0;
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
