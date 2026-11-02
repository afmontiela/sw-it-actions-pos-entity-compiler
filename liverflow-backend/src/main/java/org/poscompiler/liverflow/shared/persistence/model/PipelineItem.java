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

/**
 * One XML / item produced by the parser and its downstream response(s). Collection name
 * {@code pipelineItems}; Mongo {@code _id} is the natural {@link #fileName} (the XML file
 * name is unique per run and short enough to use as a document key).
 *
 * <p>The item exists in one of three well-formed states, driven by the arrival order of
 * the parse and response events:
 * <ul>
 *   <li>{@code PARSED} — parse event arrived, no response yet.</li>
 *   <li>{@code PARSED_PENDING} — response arrived first (reordering); {@link #parsed} is
 *       {@code null} until the parse catches up.</li>
 *   <li>{@code ACCEPTED} / {@code REJECTED} — both sides are in and the downstream API
 *       either accepted the item or didn't.</li>
 * </ul>
 */
@Document(collection = "pipelineItems")
@CompoundIndexes({
        @CompoundIndex(name = "correlationId_status", def = "{'correlationId': 1, 'status': 1}"),
        @CompoundIndex(name = "status_updatedAt", def = "{'status': 1, 'updatedAt': 1}")
})
public class PipelineItem {

    public enum Status {
        PARSED,
        PARSED_PENDING,
        ACCEPTED,
        REJECTED
    }

    @Id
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
     * Projection of the XML produced by the parser. {@link #data} is a flat map of the
     * domain-relevant fields extracted from the XML — for {@code exchangeRate}, that means
     * {@code fromCurrencyId}, {@code toCurrencyId}, {@code regionId}, {@code buyRate},
     * {@code sellRate}. Entities beyond exrates can extend the map without a schema change.
     */
    public static class Parsed {
        private String messageId;
        private String moduleName;
        private Instant publishedAt;
        private Map<String, Object> data;
        /**
         * Back-reference to the {@code pipelineEvents._id} of the
         * {@code WORKER_MESSAGING_REQUEST} event whose payload IS the raw XML of this
         * item. Enables deep-linking the UI straight to the raw XML via a single
         * {@code findById}. {@code null} for items created before this field existed.
         * The whole {@code Parsed} struct is {@code null} for items in state
         * {@code PARSED_PENDING} (response arrived first), so the pointer only exists
         * once the parse event is in.
         */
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
     * One acknowledgement from the downstream API. The array of {@link Response} on the
     * owning item is deduplicated by {@link #messageId} — reentries from Pub/Sub never
     * grow the array a second time.
     */
    public static class Response {
        private String messageId;
        private Instant publishedAt;
        private Integer acceptedCount;
        /**
         * Back-reference to the {@code pipelineEvents._id} of the
         * {@code WORKER_MESSAGING_RESPONSE} event that produced this entry. Enables
         * deep-linking the UI straight to the raw response payload. {@code null} for
         * response entries pushed before this field existed. The dedup predicate on
         * {@code messageId} ensures Pub/Sub re-deliveries never insert a 2nd entry with
         * a different {@code eventId} for the same logical response.
         */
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
