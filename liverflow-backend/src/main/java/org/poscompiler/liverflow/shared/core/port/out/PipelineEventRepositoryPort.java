package org.poscompiler.liverflow.shared.core.port.out;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;

/**
 * Outbound port — persistence of {@link PipelineEvent} documents. Fase 3 of the hexagonal
 * refactor plugs a Mongo-backed adapter under this port; Fase 1 only declares the contract.
 *
 * <p><strong>Idempotency lives in the adapter, not here.</strong> The contract exposed by
 * this port is "appending an event with the same {@code (listener, messageId)} twice is a
 * no-op write and both calls return the same persisted document" — the mechanics (unique
 * compound index + {@code findAndModify(upsert=true) + $setOnInsert}) are a detail of the
 * Mongo adapter. The core only promises that re-deliveries from Pub/Sub never create
 * duplicate rows.
 *
 * <p>Firmas mínimas (design D5). Fase 3 extiende este puerto con filtros que hoy están en
 * {@code rest.PipelineEventsController} (dynamic criteria over listener/stage/correlationId
 * with pagination).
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
     * in attribute {@code x-gcs-message-id}). Added in Fase 2 — the Fase 1 minimal
     * signature deliberately deferred this method; Fase 3 will plug the Mongo adapter.
     *
     * <p>Returns the matched event with its full payload (so the caller can parse
     * {@code size} / {@code md5Hash} from the upload JSON) or an empty optional for the
     * reordering branch (orchestrator arrived before its upload).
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
     * Paginated listing of events for the read side (Fase 6 — route of
     * {@code GET /api/pipeline/events}). Sort order is {@code publishTime ASC} (oldest
     * first, matches the ingest order expected by the UI timeline). Filters are applied
     * only when the matching {@link EventListCriteria} field is non-null; the "at least
     * one filter" invariant is enforced by the criteria's compact constructor so by the
     * time this method is called the adapter can safely assume at least one of
     * {@code correlationId}, {@code listener}, {@code stage} is set.
     *
     * @param criteria filter + pagination; never {@code null}; already validated
     * @return a non-null {@link PageOf} of {@link PipelineEvent} core records (with their
     *         hex ids assigned)
     */
    PageOf<PipelineEvent> findEvents(EventListCriteria criteria);
}
