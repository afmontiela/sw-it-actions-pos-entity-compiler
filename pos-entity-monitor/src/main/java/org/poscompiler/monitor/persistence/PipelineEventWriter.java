package org.poscompiler.monitor.persistence;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Persists one incoming Pub/Sub message as a {@link PipelineEvent} in Mongo, idempotently
 * by the natural key {@code (listener, messageId)}. Returns the persisted (or pre-existing)
 * document so the caller — {@link PipelineRunService} — can keep processing immediately
 * without a second round-trip.
 *
 * <p>Upsert is implemented with {@code findAndModify(upsert=true, returnNew=true)} using
 * {@code $setOnInsert} for every field: a re-delivery of the same message is a no-op write
 * (the existing document is returned verbatim). This is the single point in the pipeline
 * where Pub/Sub at-least-once semantics are collapsed into exactly-once storage; everything
 * downstream can rely on receiving each {@code (listener, messageId)} tuple only once per
 * actual logical event, even if the handler is invoked multiple times.
 *
 * <p>Known attribute keys extracted from the Pub/Sub message (missing keys leave the field
 * {@code null}):
 * <ul>
 *   <li>{@value #ATTR_CORRELATION_ID} → {@link PipelineEvent#getCorrelationId()}</li>
 *   <li>{@value #ATTR_FILE_NAME} → {@link PipelineEvent#getFileName()}</li>
 *   <li>{@value #ATTR_MODULE_NAME} → {@link PipelineEvent#getModuleName()}</li>
 * </ul>
 */
@Component
public class PipelineEventWriter {

    public static final String ATTR_CORRELATION_ID = "x-correlation-id";
    public static final String ATTR_FILE_NAME = "x-file-name";
    public static final String ATTR_MODULE_NAME = "x-module-name";

    private final MongoTemplate mongoTemplate;

    public PipelineEventWriter(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /**
     * Persist (or dedupe) the given Pub/Sub message.
     *
     * @param message  the message as decoded by the framework
     * @param listener the kebab-case listener name declared in {@code application.yml}
     * @param stage    the normalized stage this listener belongs to
     * @return the stored document (newly created or pre-existing); never {@code null}
     */
    public PipelineEvent append(PubSubIncomingMessage message, String listener, PipelineStage stage) {
        Map<String, String> attributes = message.attributes() == null
                ? Map.of()
                : new HashMap<>(message.attributes());

        Query query = Query.query(Criteria
                .where("listener").is(listener)
                .and("messageId").is(message.messageId()));

        Update update = new Update()
                .setOnInsert("listener", listener)
                .setOnInsert("stage", stage)
                .setOnInsert("messageId", message.messageId())
                .setOnInsert("correlationId", attributes.get(ATTR_CORRELATION_ID))
                .setOnInsert("fileName", attributes.get(ATTR_FILE_NAME))
                .setOnInsert("moduleName", attributes.get(ATTR_MODULE_NAME))
                .setOnInsert("attributes", attributes)
                .setOnInsert("payloadRaw", message.payloadAsUtf8())
                .setOnInsert("publishTime", message.publishTime())
                .setOnInsert("receivedAt", Instant.now());

        FindAndModifyOptions options = FindAndModifyOptions.options()
                .upsert(true)
                .returnNew(true);

        return mongoTemplate.findAndModify(query, update, options, PipelineEvent.class);
    }
}
