package org.poscompiler.liverflow.shared.core.port.in;

import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;

/**
 * Query parameters for {@link QueryPipelineRunUseCase#listItemsOfRun(String, ItemListCriteria)}
 * — the paginated listing of items of a given run exposed as
 * {@code GET /api/pipeline/runs/{correlationId}/items}.
 *
 * <p>Note that the {@code correlationId} is <strong>NOT</strong> part of this criteria.
 * It is a separate first-class argument of the use-case method because it is the identity
 * of the parent aggregate, not a filter: a request without a valid {@code correlationId}
 * cannot possibly resolve ("list items of nothing"). Keeping the two separate makes the
 * contract honest — the service enforces "run must exist" as a precondition
 * ({@link org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException}), while this
 * record only carries the actual query dimensions.
 *
 * <p><strong>Nullable fields = "no filter"</strong>: a {@code null} {@code status} means
 * "list all items of this run regardless of status". The {@code status} dimension is typed
 * as the core enum {@link PipelineItemStatus} per design D2 (controller parses String →
 * enum at the HTTP boundary with the byte-exact {@code 400 "Invalid item status: ..."}
 * message pinned by existing tests).
 *
 * <p>Compact constructor normalises {@code page}/{@code pageSize} with the same rules as
 * {@link RunListCriteria} (negative page → 0, pageSize {@code < 1} → 1). The upper clamp
 * of {@code pageSize} is the REST controller's job (see design D4).
 *
 * @param status   optional item status filter; {@code null} = no filter
 * @param page     0-based page index (normalised to {@code >= 0})
 * @param pageSize requested page size (normalised to {@code >= 1}; upper clamp happens in
 *                 the REST controller)
 */
public record ItemListCriteria(PipelineItemStatus status, int page, int pageSize) {

    public ItemListCriteria {
        page = Math.max(0, page);
        pageSize = Math.max(1, pageSize);
    }
}
