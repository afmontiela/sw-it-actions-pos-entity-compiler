package org.poscompiler.liverflow.query.core.port.in;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;

/**
 * Inbound port — look up a {@link PipelineItem} aggregate by its filename. Routes
 * {@code rest.PipelineItemsController} through the core.
 *
 * <p>Fase 6 deliberately keeps this port minimal (findById only). The "list items of a
 * run" operation lives in {@link QueryPipelineRunUseCase#listItemsOfRun(String, ItemListCriteria)}
 * because that endpoint is scoped to a specific run and carries the "run must exist"
 * invariant — see Fase 6 design D6. There is no global "list all items" endpoint, so no
 * matching {@code list(ItemListCriteria)} belongs here.
 */
public interface QueryPipelineItemUseCase {

    /**
     * Look up an item by its {@code fileName} (Mongo {@code _id}). Empty {@link Optional}
     * when not found — the REST layer translates to {@code 404}.
     */
    Optional<PipelineItem> findById(String fileName);
}
