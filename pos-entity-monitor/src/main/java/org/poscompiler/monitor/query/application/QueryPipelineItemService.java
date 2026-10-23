package org.poscompiler.monitor.query.application;

import java.util.Optional;

import org.poscompiler.monitor.shared.core.model.PipelineItem;
import org.poscompiler.monitor.query.core.port.in.QueryPipelineItemUseCase;
import org.poscompiler.monitor.shared.core.port.out.PipelineItemRepositoryPort;
import org.springframework.stereotype.Service;

/**
 * Application service — implements {@link QueryPipelineItemUseCase}. Trivial pass-through
 * to {@link PipelineItemRepositoryPort#findById(String)}: the item use case has no listing
 * operation (per-run listing lives in {@code QueryPipelineRunUseCase.listItemsOfRun} — see
 * Fase 6 design D6), so this service is nearly empty by design.
 */
@Service
public class QueryPipelineItemService implements QueryPipelineItemUseCase {

    private final PipelineItemRepositoryPort itemPort;

    public QueryPipelineItemService(PipelineItemRepositoryPort itemPort) {
        this.itemPort = itemPort;
    }

    @Override
    public Optional<PipelineItem> findById(String fileName) {
        return itemPort.findById(fileName);
    }
}
