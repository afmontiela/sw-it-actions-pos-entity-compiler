package org.poscompiler.liverflow.shared.persistence.model;

import java.time.Instant;
import java.util.Map;

import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Append-only record of a single Pub/Sub message consumed by the monitor. Collection name
 * {@code pipelineEvents} and all field names are camelCase (set via field names; Spring
 * Data uses the Java name verbatim unless a {@code @Field} annotation overrides it).
 *
 * <p>Idempotency is enforced by a unique compound index on {@code (listener, messageId)}
 * — see also {@link org.poscompiler.liverflow.shared.persistence.MongoIndexInitializer}. The
 * {@link CompoundIndexes} annotation here is purely declarative so the shape is
 * discoverable from the model; the actual index creation is centralized in the initializer
 * so startup can fail fast if Mongo is unreachable.
 */
@Document(collection = "pipelineEvents")
@CompoundIndexes({
        @CompoundIndex(name = "listener_messageId_unique", def = "{'listener': 1, 'messageId': 1}", unique = true),
        @CompoundIndex(name = "correlationId_publishTime", def = "{'correlationId': 1, 'publishTime': 1}"),
        @CompoundIndex(name = "stage_messageId", def = "{'stage': 1, 'messageId': 1}")
})
public class PipelineEvent {

    @Id
    private ObjectId id;

    private String listener;
    private PipelineStage stage;
    private String messageId;
    private String correlationId;
    private String fileName;
    private String moduleName;
    private Map<String, String> attributes;
    private String payloadRaw;
    private Instant publishTime;
    private Instant receivedAt;
    private Instant republishedAt;
    private String republishedMessageId;
    private Integer republishCount;

    public PipelineEvent() {
    }

    public ObjectId getId() {
        return id;
    }

    public void setId(ObjectId id) {
        this.id = id;
    }

    public String getListener() {
        return listener;
    }

    public void setListener(String listener) {
        this.listener = listener;
    }

    public PipelineStage getStage() {
        return stage;
    }

    public void setStage(PipelineStage stage) {
        this.stage = stage;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getModuleName() {
        return moduleName;
    }

    public void setModuleName(String moduleName) {
        this.moduleName = moduleName;
    }

    public Map<String, String> getAttributes() {
        return attributes;
    }

    public void setAttributes(Map<String, String> attributes) {
        this.attributes = attributes;
    }

    public String getPayloadRaw() {
        return payloadRaw;
    }

    public void setPayloadRaw(String payloadRaw) {
        this.payloadRaw = payloadRaw;
    }

    public Instant getPublishTime() {
        return publishTime;
    }

    public void setPublishTime(Instant publishTime) {
        this.publishTime = publishTime;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(Instant receivedAt) {
        this.receivedAt = receivedAt;
    }

    public Instant getRepublishedAt() {
        return republishedAt;
    }

    public void setRepublishedAt(Instant republishedAt) {
        this.republishedAt = republishedAt;
    }

    public String getRepublishedMessageId() {
        return republishedMessageId;
    }

    public void setRepublishedMessageId(String republishedMessageId) {
        this.republishedMessageId = republishedMessageId;
    }

    public Integer getRepublishCount() {
        return republishCount;
    }

    public void setRepublishCount(Integer republishCount) {
        this.republishCount = republishCount;
    }
}
