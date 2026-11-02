package org.poscompiler.liverflow.query.core.port.in;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;

/**
 * Inbound port — read operations on {@link PipelineEvent} aggregates. Routes
 * {@code rest.PipelineEventsController} through the core.
 *
 * <p>Fase 6 extends the Fase 1 stub with {@link #list(EventListCriteria)}, the paginated
 * listing backing {@code GET /api/pipeline/events}. The listing is always filtered: the
 * {@link EventListCriteria} compact constructor enforces "at least one of correlationId,
 * listener, stage must be present" as a domain invariant (defence in depth with the REST
 * controller's own 400-handling — see Fase 6 design D5). Rationale: {@code pipelineEvents}
 * is append-only and grows unboundedly, so an unfiltered scan would degrade the collection.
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
     * Paginated listing of events sorted by {@code publishTime ASC}. The REST controller
     * is expected to pre-validate "at least one filter" with the byte-exact message
     * pinned by {@code PipelineEventsControllerTest} before building the criteria; this
     * use case trusts the {@link EventListCriteria} invariant and performs no additional
     * validation.
     *
     * @param criteria filter + pagination; never {@code null}; already validated by its
     *                 compact constructor
     * @return a non-null {@link PageOf}; {@code items} may be empty when no events match
     */
    PageOf<PipelineEvent> list(EventListCriteria criteria);
}
