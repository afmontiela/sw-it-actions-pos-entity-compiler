package org.poscompiler.liverflow.query.core.port.in;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException;

/**
 * Inbound port — read operations on {@link PipelineRun} aggregates and on the items that
 * belong to a given run. Routes {@code rest.PipelineRunsController} through the core.
 *
 * <p>Fase 6 extends the Fase 1 stub (which only declared {@code findById}) with:
 * <ul>
 *   <li>{@link #list(RunListCriteria)} — paginated listing backing {@code GET /api/pipeline/runs}.</li>
 *   <li>{@link #listItemsOfRun(String, ItemListCriteria)} — paginated listing of a run's
 *       items backing {@code GET /api/pipeline/runs/{correlationId}/items}, with
 *       precondition "run exists" enforced via {@link PipelineRunNotFoundException}.</li>
 * </ul>
 *
 * <p>The {@code listItemsOfRun} method lives here (not in {@link QueryPipelineItemUseCase})
 * because the endpoint it serves is semantically "items OF this run", so the invariant
 * "the run exists" is part of the method's contract — see Fase 6 design D6.
 */
public interface QueryPipelineRunUseCase {

    /**
     * Look up a run by its {@code correlationId} (Mongo {@code _id}). Empty
     * {@link Optional} when not found — the REST layer translates to {@code 404}.
     */
    Optional<PipelineRun> findById(String correlationId);

    /**
     * Paginated listing of runs sorted by {@code lastEventAt DESC}. Filters are applied
     * only when the corresponding {@code criteria} field is non-null (see
     * {@link RunListCriteria} javadoc for per-field semantics).
     *
     * @param criteria filter + pagination; never {@code null}
     * @return a non-null {@link PageOf}; {@code items} may be empty if the filters match
     *         no runs or the page is out of range
     */
    PageOf<PipelineRun> list(RunListCriteria criteria);

    /**
     * Paginated listing of the items belonging to the given {@code correlationId}, sorted
     * by {@code fileName ASC}. The service MUST first verify the parent run exists and
     * raise {@link PipelineRunNotFoundException} if not — this guarantees the HTTP layer
     * can translate "unknown run" to {@code 404} without conflating it with "known run,
     * zero items" (which returns {@code 200} with an empty page).
     *
     * @param correlationId identity of the parent run; never {@code null}/blank
     * @param criteria      filter + pagination; never {@code null}
     * @return a non-null {@link PageOf}; empty {@code items} = run exists but has no
     *         matching items
     * @throws PipelineRunNotFoundException when {@code correlationId} does not match any
     *                                      existing run
     */
    PageOf<PipelineItem> listItemsOfRun(String correlationId, ItemListCriteria criteria);
}
