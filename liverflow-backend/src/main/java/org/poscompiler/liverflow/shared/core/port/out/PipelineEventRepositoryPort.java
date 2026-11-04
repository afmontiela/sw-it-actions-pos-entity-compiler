package org.poscompiler.liverflow.shared.core.port.out;

import java.time.Instant;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;

/**
 * Outbound port — persistence of {@link PipelineEvent} documents.
 */
public interface PipelineEventRepositoryPort {

    /**
     * Append an event, honouring idempotency by {@code (listener, messageId)}. If an event
     * with the same pair already exists, returns the pre-existing document unchanged;
     * otherwise persists the new event and returns the just-inserted document (with its
     * assigned hex {@code id}).
     *
     * @param event the event to append; its {@code id} must be {@code null} (the adapter
     *              assigns the hex id).
     * @return the persisted event — either freshly inserted or the pre-existing one.
     */
    PipelineEvent append(PipelineEvent event);

    /**
     * Look up a single event by its hex {@code id} (24-char hex string, mapped to Mongo's
     * {@code ObjectId} at the adapter boundary). Empty {@link Optional} when not found —
     * callers get a 404 upstream via {@code core.port.in.QueryPipelineEventUseCase}.
     */
    Optional<PipelineEvent> findById(String id);

    /**
     * Join lookup used by {@code core.service.PipelineProjection} to pair an
     * {@code ORCHESTRATOR} event with its matching {@code GCS_UPLOAD} event (same
     * {@code messageId} on the GCS notification topic, carried over by the orchestrator
     * in attribute {@code x-gcs-message-id}).
     */
    Optional<PipelineEvent> findByStageAndMessageId(PipelineStage stage, String messageId);

    /**
     * Fallback join lookup for {@code ORCHESTRATOR} events that carry {@code filePath}
     * ({@code gs://<bucket>/<objectId>}) in their JSON payload instead of the
     * {@code x-gcs-message-id} Pub/Sub attribute (e.g. {@code orchestrator-prices}).
     */
    default Optional<PipelineEvent> findLatestGcsUploadByBucketAndObjectId(String bucket, String objectId) {
        return Optional.empty();
    }

    /**
     * Atomically records a DLQ republish operation on the event identified by {@code id},
     * setting {@code republishedAt} and {@code republishedMessageId} and incrementing
     * {@code republishCount} by 1. Returns the updated event.
     */
    default Optional<PipelineEvent> recordRepublish(String id, Instant republishedAt, String republishedMessageId) {
        return Optional.empty();
    }

    /**
     * Paginated listing of events for the read side ({@code GET /api/pipeline/events}).
     */
    PageOf<PipelineEvent> findEvents(EventListCriteria criteria);
}
