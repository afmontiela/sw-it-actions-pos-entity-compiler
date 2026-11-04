package org.poscompiler.liverflow.query.core.port.in;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;

/**
 * Inbound port — read and operator-retry operations on {@link PipelineEvent} aggregates.
 * Routes {@code rest.PipelineEventsController} through the core.
 */
public interface QueryPipelineEventUseCase {

    /**
     * Look up an event by its hex id (24-char hex string). Empty {@link Optional} when
     * not found — the REST layer translates to {@code 404}. Validation of the hex format
     * itself happens upstream in the REST controller (returns {@code 400} for invalid
     * hex), so this port assumes a syntactically valid id.
     */
    Optional<PipelineEvent> findById(String id);

    /**
     * Paginated listing of events sorted by {@code publishTime ASC}.
     */
    PageOf<PipelineEvent> list(EventListCriteria criteria);

    /**
     * Republishes a {@code DLQ}-stage event back to its corresponding principal Pub/Sub
     * topic, stripping {@code CloudPubSubDeadLetter*} attributes and adding
     * {@code x-dlq-republished-from-event-id} and {@code x-dlq-republished-at}, then
     * atomically records the republish metadata on the persisted event.
     *
     * @param id 24-character hex id of the DLQ event
     * @return {@link Optional#empty()} if the event does not exist (translated to 404),
     *         or the updated {@link PipelineEvent}
     * @throws IllegalArgumentException if the event exists but its stage is not {@code DLQ}
     *                                  (translated to 400 Bad Request)
     */
    default Optional<PipelineEvent> republishDlqEvent(String id) {
        return Optional.empty();
    }
}
