package org.poscompiler.liverflow.shared.persistence.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * End-to-end aggregation of a single upload through the ingestion pipeline. Collection
 * name {@code pipelineRuns}; the Mongo {@code _id} is the natural
 * {@link #correlationId} propagated by the orchestrator — one upload yields one run.
 *
 * <p>The run is populated incrementally as events arrive — some fields (e.g. {@code source.size},
 * {@code source.md5Hash}) only materialize when the matching {@code gcsUpload} event is
 * joined by {@code source.gcsMessageId}, so late arrivals of either side are tolerated.
 */
@Document(collection = "pipelineRuns")
@CompoundIndexes({
        @CompoundIndex(name = "source_bucket_object_generation",
                def = "{'source.bucket': 1, 'source.objectId': 1, 'source.generation': 1}"),
        @CompoundIndex(name = "status_lastEventAt", def = "{'status': 1, 'lastEventAt': 1}")
})
public class PipelineRun {

    public enum Status {
        UPLOADED,
        DISPATCHED,
        IN_PROGRESS,
        COMPLETED,
        PARTIAL,
        STALLED
    }

    @Id
    private String correlationId;

    private String entity;
    private Source source;
    private List<Chunk> chunks = new ArrayList<>();
    private Counters counters = new Counters();
    private Status status;
    private Instant uploadedAt;
    private Instant dispatchedAt;
    private Instant lastEventAt;
    private Instant completedAt;

    public PipelineRun() {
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

    public Source getSource() {
        return source;
    }

    public void setSource(Source source) {
        this.source = source;
    }

    public List<Chunk> getChunks() {
        return chunks;
    }

    public void setChunks(List<Chunk> chunks) {
        this.chunks = chunks;
    }

    public Counters getCounters() {
        return counters;
    }

    public void setCounters(Counters counters) {
        this.counters = counters;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public Instant getUploadedAt() {
        return uploadedAt;
    }

    public void setUploadedAt(Instant uploadedAt) {
        this.uploadedAt = uploadedAt;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public void setDispatchedAt(Instant dispatchedAt) {
        this.dispatchedAt = dispatchedAt;
    }

    public Instant getLastEventAt() {
        return lastEventAt;
    }

    public void setLastEventAt(Instant lastEventAt) {
        this.lastEventAt = lastEventAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    /**
     * Source metadata of the upload that triggered the run. Populated primarily from the
     * orchestrator event (which carries {@code x-source-*} attributes) and completed with
     * {@code size} / {@code md5Hash} from the enclosed {@code gcsUpload} event when it is
     * available (joined by {@link #gcsMessageId}).
     */
    public static class Source {
        private String bucket;
        private String objectId;
        private String generation;
        private String gcsMessageId;
        private Long size;
        private String md5Hash;
        /**
         * Back-reference to the {@code pipelineEvents._id} of the {@code GCS_UPLOAD}
         * event that originated this run. Enables deep-linking the UI straight to the
         * raw upload payload via a single {@code findById} on {@code pipelineEvents},
         * without having to query by {@code (listener, messageId)}. {@code null} for
         * documents created before this field existed, or during the window where the
         * orchestrator event has arrived but the matching upload has not (reordering).
         */
        private ObjectId uploadEventId;
        /**
         * Back-reference to the {@code pipelineEvents._id} of the {@code ORCHESTRATOR}
         * event that dispatched this run. Same contract as {@link #uploadEventId}:
         * seeded on the first non-reentry delivery and left {@code null} for legacy
         * documents. Deterministic across Pub/Sub re-deliveries because
         * {@code PipelineEventWriter} dedupes by {@code (listener, messageId)} —
         * subsequent attempts resolve to the same {@code ObjectId}.
         */
        private ObjectId orchestratorEventId;

        public Source() {
        }

        public String getBucket() {
            return bucket;
        }

        public void setBucket(String bucket) {
            this.bucket = bucket;
        }

        public String getObjectId() {
            return objectId;
        }

        public void setObjectId(String objectId) {
            this.objectId = objectId;
        }

        public String getGeneration() {
            return generation;
        }

        public void setGeneration(String generation) {
            this.generation = generation;
        }

        public String getGcsMessageId() {
            return gcsMessageId;
        }

        public void setGcsMessageId(String gcsMessageId) {
            this.gcsMessageId = gcsMessageId;
        }

        public Long getSize() {
            return size;
        }

        public void setSize(Long size) {
            this.size = size;
        }

        public String getMd5Hash() {
            return md5Hash;
        }

        public void setMd5Hash(String md5Hash) {
            this.md5Hash = md5Hash;
        }

        public ObjectId getUploadEventId() {
            return uploadEventId;
        }

        public void setUploadEventId(ObjectId uploadEventId) {
            this.uploadEventId = uploadEventId;
        }

        public ObjectId getOrchestratorEventId() {
            return orchestratorEventId;
        }

        public void setOrchestratorEventId(ObjectId orchestratorEventId) {
            this.orchestratorEventId = orchestratorEventId;
        }
    }

    /**
     * One slice dispatched by the orchestrator for this run. Multi-chunk fanout isn't
     * exercised today (exrates uploads are always single-chunk), but the schema already
     * accommodates it so parsers for other entities can add chunks without a schema change.
     */
    public static class Chunk {
        private Integer chunkIndex;
        private Integer totalChunkCount;
        private Integer startLine;
        private Integer endLine;
        private String filePath;
        private String messageId;

        public Chunk() {
        }

        public Integer getChunkIndex() {
            return chunkIndex;
        }

        public void setChunkIndex(Integer chunkIndex) {
            this.chunkIndex = chunkIndex;
        }

        public Integer getTotalChunkCount() {
            return totalChunkCount;
        }

        public void setTotalChunkCount(Integer totalChunkCount) {
            this.totalChunkCount = totalChunkCount;
        }

        public Integer getStartLine() {
            return startLine;
        }

        public void setStartLine(Integer startLine) {
            this.startLine = startLine;
        }

        public Integer getEndLine() {
            return endLine;
        }

        public void setEndLine(Integer endLine) {
            this.endLine = endLine;
        }

        public String getFilePath() {
            return filePath;
        }

        public void setFilePath(String filePath) {
            this.filePath = filePath;
        }

        public String getMessageId() {
            return messageId;
        }

        public void setMessageId(String messageId) {
            this.messageId = messageId;
        }
    }

    /**
     * Running totals, incremented atomically with {@code $inc} as events arrive. Status
     * transitions ({@code DISPATCHED} → {@code IN_PROGRESS} → {@code COMPLETED} /
     * {@code PARTIAL}) are driven by comparing these counters to each other and to
     * {@link #expectedItems}.
     */
    public static class Counters {
        private Integer expectedItems;
        private Integer parsed = 0;
        private Integer responded = 0;
        private Integer accepted = 0;

        public Counters() {
        }

        public Integer getExpectedItems() {
            return expectedItems;
        }

        public void setExpectedItems(Integer expectedItems) {
            this.expectedItems = expectedItems;
        }

        public Integer getParsed() {
            return parsed;
        }

        public void setParsed(Integer parsed) {
            this.parsed = parsed;
        }

        public Integer getResponded() {
            return responded;
        }

        public void setResponded(Integer responded) {
            this.responded = responded;
        }

        public Integer getAccepted() {
            return accepted;
        }

        public void setAccepted(Integer accepted) {
            this.accepted = accepted;
        }
    }
}
