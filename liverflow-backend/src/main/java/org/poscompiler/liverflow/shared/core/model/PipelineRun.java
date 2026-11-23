package org.poscompiler.liverflow.shared.core.model;

import java.time.Instant;
import java.util.List;

/**
 * Core (domain) record of an end-to-end pipeline run — one upload or BigQuery extraction
 * through Source → Orchestrator (Control + Chunks) → Parser Telemetry → Worker Persistence
 * → Messaging → Enactor. Mongo {@code _id} is the natural {@link #correlationId}
 * propagated by the orchestrator.
 */
public record PipelineRun(
        String correlationId,
        String entity,
        Source source,
        Control control,
        ParserTelemetry parserTelemetry,
        WorkerPersistence workerPersistence,
        List<Chunk> chunks,
        Counters counters,
        PipelineRunStatus status,
        Instant uploadedAt,
        Instant dispatchedAt,
        Instant lastEventAt,
        Instant completedAt) {

    public PipelineRun {
        if (chunks == null) {
            chunks = List.of();
        }
    }

    public PipelineRun(
            String correlationId,
            String entity,
            Source source,
            List<Chunk> chunks,
            Counters counters,
            PipelineRunStatus status,
            Instant uploadedAt,
            Instant dispatchedAt,
            Instant lastEventAt,
            Instant completedAt) {
        this(
                correlationId,
                entity,
                source,
                null,
                null,
                null,
                chunks,
                counters,
                status,
                uploadedAt,
                dispatchedAt,
                lastEventAt,
                completedAt);
    }

    public record Source(
            String type,
            String uri,
            String bucket,
            String objectId,
            String generation,
            String gcsMessageId,
            Long size,
            String md5Hash,
            BigQuerySource bigQuery,
            String uploadEventId,
            String orchestratorEventId) {

        public Source(
                String bucket,
                String objectId,
                String generation,
                String gcsMessageId,
                Long size,
                String md5Hash,
                String uploadEventId,
                String orchestratorEventId) {
            this(
                    null,
                    null,
                    bucket,
                    objectId,
                    generation,
                    gcsMessageId,
                    size,
                    md5Hash,
                    null,
                    uploadEventId,
                    orchestratorEventId);
        }
    }

    public record BigQuerySource(
            String projectId,
            String dataset,
            String viewName,
            String jobId,
            Instant queryTimestamp,
            String filterCriteria) {
    }

    public record Control(
            String headerRaw,
            Integer expectedRecords,
            Integer physicalRecords,
            Boolean matches,
            Integer discrepancy,
            String status,
            Integer totalChunkCount,
            String eventId) {
    }

    public record ParserTelemetry(
            Integer expectedChunkRecords,
            Integer recordsRead,
            Integer recordsValidFormat,
            Integer recordsInvalidFormat,
            Integer recordsFilteredOut,
            Integer completedChunks,
            List<Integer> processedChunkIndices,
            List<ErrorSample> errorsSample,
            List<String> eventIds) {

        public ParserTelemetry {
            processedChunkIndices = processedChunkIndices == null ? List.of() : List.copyOf(processedChunkIndices);
            errorsSample = errorsSample == null ? List.of() : List.copyOf(errorsSample);
            eventIds = eventIds == null ? List.of() : List.copyOf(eventIds);
        }
    }

    public record ErrorSample(
            Integer chunkIndex,
            Integer line,
            String recordKey,
            String errorCode,
            String message) {
    }

    public record WorkerPersistence(
            String stateCollection,
            String batchesCollection,
            Integer recordsEvaluated,
            Integer recordsInserted,
            Integer recordsUpdated,
            Integer recordsUnchanged,
            Integer recordsDbError,
            Integer recordsToEmit,
            Integer batchesSaved,
            Integer completedChunks,
            List<Integer> processedChunkIndices,
            List<PersistedBatch> batches,
            List<String> eventIds) {

        public WorkerPersistence {
            processedChunkIndices = processedChunkIndices == null ? List.of() : List.copyOf(processedChunkIndices);
            batches = batches == null ? List.of() : List.copyOf(batches);
            eventIds = eventIds == null ? List.of() : List.copyOf(eventIds);
        }
    }

    public record PersistedBatch(
            Integer chunkIndex,
            Integer batchSeq,
            String batchKey,
            String fileName,
            Integer recordCount) {
    }

    public record Chunk(
            Integer chunkIndex,
            Integer totalChunkCount,
            Integer startLine,
            Integer endLine,
            String filePath,
            String messageId) {
    }

    public record Counters(
            Integer expectedItems,
            Integer parsed,
            Integer responded,
            Integer accepted,
            Integer dlq) {

        public Counters(
                Integer expectedItems,
                Integer parsed,
                Integer responded,
                Integer accepted) {
            this(expectedItems, parsed, responded, accepted, 0);
        }
    }
}
