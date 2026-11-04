package org.poscompiler.liverflow.shared.core.model;

import java.time.Instant;
import java.util.List;

/**
 * Core (domain) record of an end-to-end pipeline run — one upload through
 * GCS → Orchestrator → Parser → Messaging → Enactor. Mongo {@code _id} is the natural
 * {@link #correlationId} propagated by the orchestrator.
 *
 * <p>Isomorphic field-by-field with {@code persistence.model.PipelineRun}, with these
 * boundary translations handled by the Fase 3 mapper:
 *
 * <ul>
 *   <li>{@link Source#uploadEventId} and {@link Source#orchestratorEventId} are 24-char
 *       hex {@code String} here (design D2); the {@code @Document} keeps them as
 *       {@code org.bson.types.ObjectId}.</li>
 *   <li>{@link #status} references {@link PipelineRunStatus} (top-level, design D3), not
 *       the nested enum in the persistence copy.</li>
 *   <li>The nested {@code Status} enum of the persistence record is replaced by the
 *       top-level {@link PipelineRunStatus}.</li>
 * </ul>
 *
 * <p>The run is populated incrementally as events arrive — some fields (e.g.
 * {@code source.size}, {@code source.md5Hash}) only materialize when the matching
 * {@code gcsUpload} event is joined by {@code source.gcsMessageId}, so late arrivals of
 * either side are tolerated. State transitions and counter arithmetic live in
 * {@code core.service.PipelineProjection} (Fase 2); this record is pure data.
 */
public record PipelineRun(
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

    /**
     * Compact canonical constructor — normalises {@code null} chunks to an empty immutable
     * list so callers never have to guard. {@code source} and {@code counters} are left
     * nullable intentionally: a brand-new run before any {@code orchestrator} event is
     * joined has {@code source == null}; a run that has not received any messaging event
     * yet has {@code counters == null}.
     */
    public PipelineRun {
        if (chunks == null) {
            chunks = List.of();
        }
    }

    /**
     * Source metadata of the upload that triggered the run. Populated primarily from the
     * orchestrator event (which carries {@code x-source-*} attributes) and completed with
     * {@code size} / {@code md5Hash} from the enclosed {@code gcsUpload} event when it is
     * available (joined by {@link #gcsMessageId}).
     *
     * @param uploadEventId       hex id of the {@code pipelineEvents} entry for the
     *                            {@code GCS_UPLOAD} event (design D2); {@code null} for
     *                            legacy docs or during the reordering window.
     * @param orchestratorEventId hex id of the {@code pipelineEvents} entry for the
     *                            {@code ORCHESTRATOR} event (design D2); same contract.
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

    /**
     * One slice dispatched by the orchestrator for this run. Multi-chunk fanout isn't
     * exercised today (exrates uploads are always single-chunk), but the schema already
     * accommodates it so parsers for other entities can add chunks without a schema change.
     */
    public record Chunk(
            Integer chunkIndex,
            Integer totalChunkCount,
            Integer startLine,
            Integer endLine,
            String filePath,
            String messageId) {
    }

    /**
     * Running totals, incremented atomically with {@code $inc} as events arrive. Status
     * transitions ({@code DISPATCHED} → {@code IN_PROGRESS} → {@code COMPLETED} /
     * {@code PARTIAL}) are driven by comparing these counters to each other and to
     * {@link #expectedItems}.
     */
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
