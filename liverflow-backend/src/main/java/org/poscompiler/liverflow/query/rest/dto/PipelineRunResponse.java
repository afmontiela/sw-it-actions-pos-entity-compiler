package org.poscompiler.liverflow.query.rest.dto;

import java.time.Instant;
import java.util.List;

/**
 * REST projection of {@code PipelineRun}. All timestamps are serialized as ISO-8601 UTC
 * with the {@code Z} suffix thanks to the module's Jackson configuration (see
 * {@code JacksonTimeConfig}). Field names and shape mirror the {@code @Document} 1:1 so
 * the frontend doesn't need a translation table, but the DTO is a SEPARATE record so a
 * new field on the entity doesn't leak to the HTTP contract until it is added here too.
 */
public record PipelineRunResponse(
        String correlationId,
        String entity,
        Source source,
        List<Chunk> chunks,
        Counters counters,
        String status,
        Instant uploadedAt,
        Instant dispatchedAt,
        Instant lastEventAt,
        Instant completedAt) {

    /**
     * {@link #uploadEventId} and {@link #orchestratorEventId} are 24-char hex strings
     * (ObjectId → hex) pointing back to the {@code pipelineEvents._id} of the GCS-upload
     * and orchestrator events that fed this run's {@code source}. Either may be {@code null}
     * for legacy documents written before the pointer fields existed, or when the matching
     * event has not yet arrived (reordering tolerated).
     */
    public record Source(
            String bucket,
            String objectId,
            String generation,
            String gcsMessageId,
            Long size,
            String md5Hash,
            String uploadEventId,
            String orchestratorEventId) {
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
