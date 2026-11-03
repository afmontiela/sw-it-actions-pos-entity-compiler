package org.poscompiler.liverflow.shared.persistence.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

/**
 * One XML / item produced by the parser and its downstream response(s). Collection name
 * {@code pipelineItems}; Mongo {@code _id} is the composite key {@code "{correlationId}:{fileName}"}
 * (or {@code fileName} when {@code correlationId} is absent) so batch filenames repeated
 * across runs (such as {@code price-batch-0-0.xml}) never collide.
 */
@Document(collection = "pipelineItems")
@CompoundIndexes({
        @CompoundIndex(name = "correlationId_status", def = "{'correlationId': 1, 'status': 1}"),
        @CompoundIndex(name = "status_updatedAt", def = "{'status': 1, 'updatedAt': 1}"),
        @CompoundIndex(name = "correlationId_fileName", def = "{'correlationId': 1, 'fileName': 1}"),
        @CompoundIndex(name = "fileName_idx", def = "{'fileName': 1}")
})
public class PipelineItem {

    public enum Status {
        PARSED,
        PARSED_PENDING,
        ACCEPTED,
        REJECTED
    }

    @Id
    private String id;

    @Field("fileName")
    private String fileName;

    private String correlationId;
    private String entity;
    private Parsed parsed;
    private List<Response> responses = new ArrayList<>();
    private Integer responseCount = 0;
    private Status status;
    private Instant updatedAt;

    public PipelineItem() {
    }

    public static String composeId(String correlationId, String fileName) {
        if (fileName == null) {
            return null;
        }
        return (correlationId == null || correlationId.isBlank())
                ? fileName
                : correlationId + ":" + fileName;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public String getEntity() {
        return entity;
    }

    public void setEntity(String entity) {
        this.entity = entity;
    }

    public Parsed getParsed() {
        return parsed;
    }

    public void setParsed(Parsed parsed) {
        this.parsed = parsed;
    }

    public List<Response> getResponses() {
        return responses;
    }

    public void setResponses(List<Response> responses) {
        this.responses = responses;
    }

    public Integer getResponseCount() {
        return responseCount;
    }

    public void setResponseCount(Integer responseCount) {
        this.responseCount = responseCount;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    /**
     * Projection of the XML produced by the parser.
     */
    public static class Parsed {
        private String messageId;
        private String moduleName;
        private Instant publishedAt;
        private Map<String, Object> data;
        private ObjectId eventId;

        public Parsed() {
        }

        public String getMessageId() {
            return messageId;
        }

        public void setMessageId(String messageId) {
            this.messageId = messageId;
        }

        public String getModuleName() {
            return moduleName;
        }

        public void setModuleName(String moduleName) {
            this.moduleName = moduleName;
        }

        public Instant getPublishedAt() {
            return publishedAt;
        }

        public void setPublishedAt(Instant publishedAt) {
            this.publishedAt = publishedAt;
        }

        public Map<String, Object> getData() {
            return data;
        }

        public void setData(Map<String, Object> data) {
            this.data = data;
        }

        public ObjectId getEventId() {
            return eventId;
        }

        public void setEventId(ObjectId eventId) {
            this.eventId = eventId;
        }
    }

    /**
     * One acknowledgement from the downstream API.
     */
    public static class Response {
        private String messageId;
        private Instant publishedAt;
        private Integer acceptedCount;
        private ObjectId eventId;

        public Response() {
        }

        public String getMessageId() {
            return messageId;
        }

        public void setMessageId(String messageId) {
            this.messageId = messageId;
        }

        public Instant getPublishedAt() {
            return publishedAt;
        }

        public void setPublishedAt(Instant publishedAt) {
            this.publishedAt = publishedAt;
        }

        public Integer getAcceptedCount() {
            return acceptedCount;
        }

        public void setAcceptedCount(Integer acceptedCount) {
            this.acceptedCount = acceptedCount;
        }

        public ObjectId getEventId() {
            return eventId;
        }

        public void setEventId(ObjectId eventId) {
            this.eventId = eventId;
        }
    }
}
