package org.poscompiler.liverflow.shared.core.port.in;

import java.util.List;

/**
 * Core-side paginated result type returned by the three query use cases
 * ({@link QueryPipelineRunUseCase}, {@link QueryPipelineItemUseCase},
 * {@link QueryPipelineEventUseCase}). Pure JDK — zero imports of Spring, Jackson, Spring
 * Data, or any adapter layer, so it can live in {@code core/port/in/} without violating
 * {@code CoreNoFrameworkImportsTest}.
 *
 * <p><strong>Relationship with {@code rest.dto.PageResponse}:</strong> same shape (same 4
 * fields in the same order), opposite direction (REST layer maps 1:1 from {@code PageOf}
 * to {@code PageResponse} inside each controller endpoint). Keeping two parallel records
 * is intentional (see Fase 6 design D3): the REST DTO carries Jackson annotations and the
 * freedom to evolve its wire format independently of the domain-facing type.
 *
 * <p>Invariants enforced in the compact constructor:
 * <ul>
 *   <li>{@code items == null} → normalised to {@link List#of()}.</li>
 *   <li>{@code totalCount < 0} → rejected with {@link IllegalArgumentException}.</li>
 *   <li>{@code page < 0} → rejected with {@link IllegalArgumentException}.</li>
 *   <li>{@code pageSize < 1} → rejected with {@link IllegalArgumentException}
 *       (a page must contain at least one slot, even if {@code items} is empty).</li>
 * </ul>
 *
 * <p>The validation is defensive: the three criteria records in this same package already
 * normalise {@code page}/{@code pageSize} at construction, and the REST controllers clamp
 * {@code pageSize} to {@code monitor.api.max-page-size} before any call reaches a use case.
 * This record exists so that <em>any</em> producer (an adapter, a future CLI, a test)
 * cannot hand off a malformed page to downstream consumers.
 *
 * @param <T>        element type (typically a core model record such as
 *                   {@code core.model.PipelineRun})
 * @param items      the page of elements; empty list for a zero-row page
 * @param totalCount total elements matching the query across all pages (not just
 *                   {@code items.size()}); callers use this to render pagination controls
 * @param page       0-based page index
 * @param pageSize   requested (and already clamped) page size
 */
public record PageOf<T>(List<T> items, long totalCount, int page, int pageSize) {

    public PageOf {
        if (items == null) {
            items = List.of();
        }
        if (totalCount < 0L) {
            throw new IllegalArgumentException("PageOf.totalCount must be >= 0, got " + totalCount);
        }
        if (page < 0) {
            throw new IllegalArgumentException("PageOf.page must be >= 0, got " + page);
        }
        if (pageSize < 1) {
            throw new IllegalArgumentException("PageOf.pageSize must be >= 1, got " + pageSize);
        }
    }
}
