package org.poscompiler.liverflow.query.application;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineRunUseCase;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException;
import org.springframework.stereotype.Service;

/**
 * Application service — implements {@link QueryPipelineRunUseCase} by delegating to the
 * outbound ports {@link PipelineRunRepositoryPort} and {@link PipelineItemRepositoryPort}.
 *
 * <p>Zero business logic beyond:
 * <ol>
 *   <li>Trivial pass-through for {@link #findById(String)} and {@link #list(RunListCriteria)}.</li>
 *   <li>Precondition enforcement in {@link #listItemsOfRun(String, ItemListCriteria)} —
 *       verifies the parent run exists BEFORE calling the item port, raising
 *       {@link PipelineRunNotFoundException} if not (Fase 6 design D6).</li>
 * </ol>
 *
 * <p>The {@code @Service} annotation lets Spring wire this into the REST controller via
 * the {@link QueryPipelineRunUseCase} interface, without the controller ever naming the
 * concrete class. Follow-up Fase 8 will tighten the arch guard to prohibit
 * framework imports from {@code application/*} — the only Spring import here is
 * {@code @Service}, so this class is already compliant with that future constraint
 * except for the annotation itself.
 */
@Service
public class QueryPipelineRunService implements QueryPipelineRunUseCase {

    private final PipelineRunRepositoryPort runPort;
    private final PipelineItemRepositoryPort itemPort;

    public QueryPipelineRunService(PipelineRunRepositoryPort runPort,
                                   PipelineItemRepositoryPort itemPort) {
        this.runPort = runPort;
        this.itemPort = itemPort;
    }

    @Override
    public Optional<PipelineRun> findById(String correlationId) {
        return runPort.findById(correlationId);
    }

    @Override
    public PageOf<PipelineRun> list(RunListCriteria criteria) {
        return runPort.findRuns(criteria);
    }

    @Override
    public PageOf<PipelineItem> listItemsOfRun(String correlationId, ItemListCriteria criteria) {
        runPort.findById(correlationId)
                .orElseThrow(() -> new PipelineRunNotFoundException(correlationId));
        return itemPort.findItemsByRun(correlationId, criteria);
    }
}
