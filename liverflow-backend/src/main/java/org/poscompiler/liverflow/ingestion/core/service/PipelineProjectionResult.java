package org.poscompiler.liverflow.ingestion.core.service;

import java.time.Instant;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;

/**
 * Discriminated result returned by {@link PipelineProjection#project}. Sealed with one
 * variant per {@link org.poscompiler.liverflow.shared.core.model.PipelineStage} + a {@link
 * NoOpResult} for events the projection decides to ignore (missing correlationId, missing
 * fileName, unparseable payload). Design D2.
 *
 * <p>Each variant carries exactly the fields its stage needs — not a generic map — so the
 * adapter pattern-matches and translates to concrete Mongo ops + broadcasts without
 * digging through attributes. Adding a new {@code PipelineStage} requires extending this
 * {@code permits} clause plus the switch in {@link PipelineProjection}.
 */
public sealed interface PipelineProjectionResult permits
        PipelineProjectionResult.NoOpResult,
        PipelineProjectionResult.GcsUploadResult,
        PipelineProjectionResult.OrchestratorControlResult,
        PipelineProjectionResult.OrchestratorResult,
        PipelineProjectionResult.ParserTelemetryResult,
        PipelineProjectionResult.WorkerPersistenceResult,
        PipelineProjectionResult.ParserOutputResult,
        PipelineProjectionResult.MessagingResponseResult,
        PipelineProjectionResult.DlqResult {

    /**
     * Event does not warrant any aggregate update (e.g. {@code ORCHESTRATOR} without
     * {@code correlationId}, parser output without {@code x-file-name}). {@link #reason}
     * is a free-form string for log output; it is NOT an identifier and callers must not
     * branch on its value.
     */
    record NoOpResult(String reason) implements PipelineProjectionResult {
    }

    /**
     * Intent: backfill {@code source.uploadEventId} on any pre-existing run whose
     * orchestrator event already recorded this upload's {@code messageId} in
     * {@code source.gcsMessageId}. The adapter runs an atomic
     * {@code findAndModify(returnNew=true)} with the {@code source.uploadEventId==null}
     * guard — a hit emits {@code runUpdated(correlationId)}, a miss (happy path, upload
     * came first) is silent.
     *
     * @param gcsMessageId   the {@code messageId} of the GCS upload event (used as the
     *                       join key).
     * @param uploadEventId  the 24-char hex id of the just-persisted {@code pipelineEvents}
     *                       document (will be converted to {@code ObjectId} by the
     *                       adapter).
     */
    record GcsUploadResult(String gcsMessageId, String uploadEventId)
            implements PipelineProjectionResult {
    }

    /**
     * Intent: upsert the {@link PipelineRun} for this {@code correlationId} with the
     * run-level {@link PipelineRun.Control} and polymorphic {@link PipelineRun.Source}
     * metadata published once per run on {@code orchestrator.control}. Does not append to
     * {@code chunks[]}. Sets {@code counters.expectedItems} directly to
     * {@link #expectedItemsSet} (when non-null) so out-of-order {@code ORCHESTRATOR} chunk
     * events never double-count expected items.
     */
    record OrchestratorControlResult(
            String correlationId,
            String entity,
            PipelineRun.Source source,
            PipelineRun.Control control,
            Instant uploadedAt,
            Instant dispatchedAt,
            Instant lastEventAt,
            Integer expectedItemsSet,
            PipelineRunStatus nextStatus) implements PipelineProjectionResult {
    }

    /**
     * Intent: upsert the {@link PipelineRun} for this {@code correlationId}. The adapter
     * builds the Mongo {@code Update} with {@code $setOnInsert} for first-time fields
     * ({@code counters.parsed}/{@code responded}/{@code accepted}/{@code dlq} seeded to 0) + {@code
     * $set} for status/source/timestamps + {@code $addToSet} for the chunk + {@code $inc}
     * for {@code counters.expectedItems}. The adapter uses {@code getUpsertedId() != null}
     * to decide between {@code runCreated} (new row in the dashboard list) and
     * {@code runUpdated}.
     *
     * @param expectedItemsInc  always 0 for chunks with missing {@code startLine} or
     *                          {@code endLine}, or when {@code control.physicalRecords}
     *                          is already present on the run; otherwise
     *                          {@code endLine - startLine + 1}.
     */
    record OrchestratorResult(
            String correlationId,
            String entity,
            PipelineRun.Source source,
            PipelineRun.Chunk chunk,
            Instant uploadedAt,
            Instant dispatchedAt,
            Instant lastEventAt,
            int expectedItemsInc,
            PipelineRunStatus nextStatus) implements PipelineProjectionResult {
    }

    /**
     * Intent: update {@code parserTelemetry} on the {@link PipelineRun} for this
     * {@code correlationId}, transition {@code DISPATCHED -> IN_PROGRESS}, and emit
     * {@code runUpdated}.
     */
    record ParserTelemetryResult(
            String correlationId,
            String entity,
            PipelineRun.ParserTelemetry parserTelemetry,
            Instant lastEventAt,
            PipelineRunStatus nextStatus) implements PipelineProjectionResult {
    }

    /**
     * Intent: update {@code workerPersistence} on the {@link PipelineRun} for this
     * {@code correlationId}, transition status (including reactive reconciliation to
     * {@code COMPLETED} / {@code PARTIAL} when all chunks have persisted and
     * {@code batchesSaved == 0} or {@code responded >= batchesSaved}), and emit
     * {@code runUpdated}.
     */
    record WorkerPersistenceResult(
            String correlationId,
            String entity,
            PipelineRun.WorkerPersistence workerPersistence,
            Instant lastEventAt,
            PipelineRunStatus nextStatus) implements PipelineProjectionResult {
    }

    /**
     * Intent: upsert the {@link PipelineItem} for this {@code fileName}. Always broadcast
     * {@code itemUpdated}; if {@link #correlationId} is non-null, also increment {@code
     * counters.parsed} on the owning run and broadcast {@code runUpdated}. The adapter
     * passes {@link #nextItemStatus} into the Mongo {@code $set} — the projection has
     * already resolved {@code PARSED_PENDING→ACCEPTED} vs. plain {@code PARSED} from the
     * context's {@code currentItem}.
     */
    record ParserOutputResult(
            String fileName,
            String correlationId,
            String entity,
            PipelineItem.Parsed parsed,
            PipelineItemStatus nextItemStatus,
            Instant updatedAt) implements PipelineProjectionResult {
    }

    /**
     * Intent: push the response onto the {@link PipelineItem#responses} array,
     * deduplicating by {@code messageId}. The adapter executes a conditional upsert and
     * tests {@code getUpsertedId() != null || getModifiedCount() > 0} to decide whether
     * the push actually mutated state (a Pub/Sub reentry hits an already-present
     * {@code messageId} and the predicate misses, so no mutation). Only when the push
     * mutated: readback the item post-push, call {@link
     * PipelineProjection#nextItemStatusAfterResponse}, set the status, broadcast {@code
     * itemUpdated}, apply {@link #ifResponseAdded}, and broadcast {@code runUpdated} if
     * {@link #correlationId} is non-null.
     */
    record MessagingResponseResult(
            String fileName,
            PipelineItem.Response response,
            String correlationId,
            Instant updatedAt,
            IfResponseAdded ifResponseAdded,
            boolean callAccepted) implements PipelineProjectionResult {

        /**
         * Conditional effects that apply ONLY when the response push actually mutated
         * state (upsert inserted or modified the array). Expresses the dependency
         * explicitly so the adapter can pattern-match without reading the field names.
         */
        public record IfResponseAdded(
                int respondedInc,
                int acceptedInc,
                boolean reconcileRunStatusAfter,
                Instant counterLastEventAt) {
        }
    }

    /**
     * Intent: increment {@code counters.dlq} on the {@link PipelineRun} for this
     * {@code correlationId}, update {@code lastEventAt}, and emit {@code runUpdated}.
     */
    record DlqResult(
            String correlationId,
            String entity,
            Instant lastEventAt) implements PipelineProjectionResult {
    }
}
