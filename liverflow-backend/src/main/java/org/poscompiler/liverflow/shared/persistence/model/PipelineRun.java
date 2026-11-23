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
 * End-to-end aggregation of a single upload or BigQuery extraction through the ingestion
 * pipeline. Collection name {@code pipelineRuns}; the Mongo {@code _id} is the natural
 * {@link #correlationId} propagated by the orchestrator.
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
        STALLED,
        CONTROL_MISMATCH
    }

    @Id
    private String correlationId;

    private String entity;
    private Source source;
    private Control control;
    private ParserTelemetry parserTelemetry;
    private WorkerPersistence workerPersistence;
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

    public Control getControl() {
        return control;
    }

    public void setControl(Control control) {
        this.control = control;
    }

    public ParserTelemetry getParserTelemetry() {
        return parserTelemetry;
    }

    public void setParserTelemetry(ParserTelemetry parserTelemetry) {
        this.parserTelemetry = parserTelemetry;
    }

    public WorkerPersistence getWorkerPersistence() {
        return workerPersistence;
    }

    public void setWorkerPersistence(WorkerPersistence workerPersistence) {
        this.workerPersistence = workerPersistence;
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

    public static class Source {
        private String type;
        private String uri;
        private String bucket;
        private String objectId;
        private String generation;
        private String gcsMessageId;
        private Long size;
        private String md5Hash;
        private BigQuerySource bigQuery;
        private ObjectId uploadEventId;
        private ObjectId orchestratorEventId;

        public Source() {
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public String getUri() {
            return uri;
        }

        public void setUri(String uri) {
            this.uri = uri;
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

        public BigQuerySource getBigQuery() {
            return bigQuery;
        }

        public void setBigQuery(BigQuerySource bigQuery) {
            this.bigQuery = bigQuery;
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

    public static class BigQuerySource {
        private String projectId;
        private String dataset;
        private String viewName;
        private String jobId;
        private Instant queryTimestamp;
        private String filterCriteria;

        public BigQuerySource() {
        }

        public String getProjectId() {
            return projectId;
        }

        public void setProjectId(String projectId) {
            this.projectId = projectId;
        }

        public String getDataset() {
            return dataset;
        }

        public void setDataset(String dataset) {
            this.dataset = dataset;
        }

        public String getViewName() {
            return viewName;
        }

        public void setViewName(String viewName) {
            this.viewName = viewName;
        }

        public String getJobId() {
            return jobId;
        }

        public void setJobId(String jobId) {
            this.jobId = jobId;
        }

        public Instant getQueryTimestamp() {
            return queryTimestamp;
        }

        public void setQueryTimestamp(Instant queryTimestamp) {
            this.queryTimestamp = queryTimestamp;
        }

        public String getFilterCriteria() {
            return filterCriteria;
        }

        public void setFilterCriteria(String filterCriteria) {
            this.filterCriteria = filterCriteria;
        }
    }

    public static class Control {
        private String headerRaw;
        private Integer expectedRecords;
        private Integer physicalRecords;
        private Boolean matches;
        private Integer discrepancy;
        private String status;
        private Integer totalChunkCount;
        private ObjectId eventId;

        public Control() {
        }

        public String getHeaderRaw() {
            return headerRaw;
        }

        public void setHeaderRaw(String headerRaw) {
            this.headerRaw = headerRaw;
        }

        public Integer getExpectedRecords() {
            return expectedRecords;
        }

        public void setExpectedRecords(Integer expectedRecords) {
            this.expectedRecords = expectedRecords;
        }

        public Integer getPhysicalRecords() {
            return physicalRecords;
        }

        public void setPhysicalRecords(Integer physicalRecords) {
            this.physicalRecords = physicalRecords;
        }

        public Boolean getMatches() {
            return matches;
        }

        public void setMatches(Boolean matches) {
            this.matches = matches;
        }

        public Integer getDiscrepancy() {
            return discrepancy;
        }

        public void setDiscrepancy(Integer discrepancy) {
            this.discrepancy = discrepancy;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public Integer getTotalChunkCount() {
            return totalChunkCount;
        }

        public void setTotalChunkCount(Integer totalChunkCount) {
            this.totalChunkCount = totalChunkCount;
        }

        public ObjectId getEventId() {
            return eventId;
        }

        public void setEventId(ObjectId eventId) {
            this.eventId = eventId;
        }
    }

    public static class ParserTelemetry {
        private Integer expectedChunkRecords = 0;
        private Integer recordsRead = 0;
        private Integer recordsValidFormat = 0;
        private Integer recordsInvalidFormat = 0;
        private Integer recordsFilteredOut = 0;
        private Integer completedChunks = 0;
        private List<Integer> processedChunkIndices = new ArrayList<>();
        private List<ErrorSample> errorsSample = new ArrayList<>();
        private List<ObjectId> eventIds = new ArrayList<>();

        public ParserTelemetry() {
        }

        public Integer getExpectedChunkRecords() {
            return expectedChunkRecords;
        }

        public void setExpectedChunkRecords(Integer expectedChunkRecords) {
            this.expectedChunkRecords = expectedChunkRecords;
        }

        public Integer getRecordsRead() {
            return recordsRead;
        }

        public void setRecordsRead(Integer recordsRead) {
            this.recordsRead = recordsRead;
        }

        public Integer getRecordsValidFormat() {
            return recordsValidFormat;
        }

        public void setRecordsValidFormat(Integer recordsValidFormat) {
            this.recordsValidFormat = recordsValidFormat;
        }

        public Integer getRecordsInvalidFormat() {
            return recordsInvalidFormat;
        }

        public void setRecordsInvalidFormat(Integer recordsInvalidFormat) {
            this.recordsInvalidFormat = recordsInvalidFormat;
        }

        public Integer getRecordsFilteredOut() {
            return recordsFilteredOut;
        }

        public void setRecordsFilteredOut(Integer recordsFilteredOut) {
            this.recordsFilteredOut = recordsFilteredOut;
        }

        public Integer getCompletedChunks() {
            return completedChunks;
        }

        public void setCompletedChunks(Integer completedChunks) {
            this.completedChunks = completedChunks;
        }

        public List<Integer> getProcessedChunkIndices() {
            return processedChunkIndices;
        }

        public void setProcessedChunkIndices(List<Integer> processedChunkIndices) {
            this.processedChunkIndices = processedChunkIndices;
        }

        public List<ErrorSample> getErrorsSample() {
            return errorsSample;
        }

        public void setErrorsSample(List<ErrorSample> errorsSample) {
            this.errorsSample = errorsSample;
        }

        public List<ObjectId> getEventIds() {
            return eventIds;
        }

        public void setEventIds(List<ObjectId> eventIds) {
            this.eventIds = eventIds;
        }
    }

    public static class ErrorSample {
        private Integer chunkIndex;
        private Integer line;
        private String recordKey;
        private String errorCode;
        private String message;

        public ErrorSample() {
        }

        public Integer getChunkIndex() {
            return chunkIndex;
        }

        public void setChunkIndex(Integer chunkIndex) {
            this.chunkIndex = chunkIndex;
        }

        public Integer getLine() {
            return line;
        }

        public void setLine(Integer line) {
            this.line = line;
        }

        public String getRecordKey() {
            return recordKey;
        }

        public void setRecordKey(String recordKey) {
            this.recordKey = recordKey;
        }

        public String getErrorCode() {
            return errorCode;
        }

        public void setErrorCode(String errorCode) {
            this.errorCode = errorCode;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }
    }

    public static class WorkerPersistence {
        private String stateCollection;
        private String batchesCollection;
        private Integer recordsEvaluated = 0;
        private Integer recordsInserted = 0;
        private Integer recordsUpdated = 0;
        private Integer recordsUnchanged = 0;
        private Integer recordsDbError = 0;
        private Integer recordsToEmit = 0;
        private Integer batchesSaved = 0;
        private Integer completedChunks = 0;
        private List<Integer> processedChunkIndices = new ArrayList<>();
        private List<PersistedBatch> batches = new ArrayList<>();
        private List<ObjectId> eventIds = new ArrayList<>();

        public WorkerPersistence() {
        }

        public String getStateCollection() {
            return stateCollection;
        }

        public void setStateCollection(String stateCollection) {
            this.stateCollection = stateCollection;
        }

        public String getBatchesCollection() {
            return batchesCollection;
        }

        public void setBatchesCollection(String batchesCollection) {
            this.batchesCollection = batchesCollection;
        }

        public Integer getRecordsEvaluated() {
            return recordsEvaluated;
        }

        public void setRecordsEvaluated(Integer recordsEvaluated) {
            this.recordsEvaluated = recordsEvaluated;
        }

        public Integer getRecordsInserted() {
            return recordsInserted;
        }

        public void setRecordsInserted(Integer recordsInserted) {
            this.recordsInserted = recordsInserted;
        }

        public Integer getRecordsUpdated() {
            return recordsUpdated;
        }

        public void setRecordsUpdated(Integer recordsUpdated) {
            this.recordsUpdated = recordsUpdated;
        }

        public Integer getRecordsUnchanged() {
            return recordsUnchanged;
        }

        public void setRecordsUnchanged(Integer recordsUnchanged) {
            this.recordsUnchanged = recordsUnchanged;
        }

        public Integer getRecordsDbError() {
            return recordsDbError;
        }

        public void setRecordsDbError(Integer recordsDbError) {
            this.recordsDbError = recordsDbError;
        }

        public Integer getRecordsToEmit() {
            return recordsToEmit;
        }

        public void setRecordsToEmit(Integer recordsToEmit) {
            this.recordsToEmit = recordsToEmit;
        }

        public Integer getBatchesSaved() {
            return batchesSaved;
        }

        public void setBatchesSaved(Integer batchesSaved) {
            this.batchesSaved = batchesSaved;
        }

        public Integer getCompletedChunks() {
            return completedChunks;
        }

        public void setCompletedChunks(Integer completedChunks) {
            this.completedChunks = completedChunks;
        }

        public List<Integer> getProcessedChunkIndices() {
            return processedChunkIndices;
        }

        public void setProcessedChunkIndices(List<Integer> processedChunkIndices) {
            this.processedChunkIndices = processedChunkIndices;
        }

        public List<PersistedBatch> getBatches() {
            return batches;
        }

        public void setBatches(List<PersistedBatch> batches) {
            this.batches = batches;
        }

        public List<ObjectId> getEventIds() {
            return eventIds;
        }

        public void setEventIds(List<ObjectId> eventIds) {
            this.eventIds = eventIds;
        }
    }

    public static class PersistedBatch {
        private Integer chunkIndex;
        private Integer batchSeq;
        private String batchKey;
        private String fileName;
        private Integer recordCount;

        public PersistedBatch() {
        }

        public Integer getChunkIndex() {
            return chunkIndex;
        }

        public void setChunkIndex(Integer chunkIndex) {
            this.chunkIndex = chunkIndex;
        }

        public Integer getBatchSeq() {
            return batchSeq;
        }

        public void setBatchSeq(Integer batchSeq) {
            this.batchSeq = batchSeq;
        }

        public String getBatchKey() {
            return batchKey;
        }

        public void setBatchKey(String batchKey) {
            this.batchKey = batchKey;
        }

        public String getFileName() {
            return fileName;
        }

        public void setFileName(String fileName) {
            this.fileName = fileName;
        }

        public Integer getRecordCount() {
            return recordCount;
        }

        public void setRecordCount(Integer recordCount) {
            this.recordCount = recordCount;
        }
    }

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

    public static class Counters {
        private Integer expectedItems;
        private Integer parsed = 0;
        private Integer responded = 0;
        private Integer accepted = 0;
        private Integer dlq = 0;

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

        public Integer getDlq() {
            return dlq;
        }

        public void setDlq(Integer dlq) {
            this.dlq = dlq;
        }
    }
}
