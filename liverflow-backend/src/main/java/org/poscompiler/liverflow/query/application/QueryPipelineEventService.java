package org.poscompiler.liverflow.query.application;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineEventUseCase;
import org.poscompiler.liverflow.shared.core.port.out.PipelineEventRepositoryPort;
import org.springframework.stereotype.Service;

/**
 * Application service — implements {@link QueryPipelineEventUseCase}. Trivial pass-through
 * to the outbound port. Zero validation: the {@link EventListCriteria} compact constructor
 * already enforces the "at least one filter" invariant, and the REST controller catches
 * the resulting {@link IllegalArgumentException} to translate it to {@code 400} with the
 * byte-exact pinned message. The service trusts both layers.
 */
@Service
public class QueryPipelineEventService implements QueryPipelineEventUseCase {

    private final PipelineEventRepositoryPort eventPort;

    public QueryPipelineEventService(PipelineEventRepositoryPort eventPort) {
        this.eventPort = eventPort;
    }

    @Override
    public Optional<PipelineEvent> findById(String id) {
        return eventPort.findById(id);
    }

    @Override
    public PageOf<PipelineEvent> list(EventListCriteria criteria) {
        return eventPort.findEvents(criteria);
    }
}
