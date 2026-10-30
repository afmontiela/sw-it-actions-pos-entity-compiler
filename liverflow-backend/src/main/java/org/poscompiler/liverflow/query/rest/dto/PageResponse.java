package org.poscompiler.liverflow.query.rest.dto;

import java.util.List;

/**
 * Envelope returned by every listing endpoint under {@code /api/pipeline/**}. Keeps the
 * four shape keys ({@code items}, {@code totalCount}, {@code page}, {@code pageSize})
 * stable so the frontend never has to infer pagination metadata from the response.
 *
 * <p>{@code totalCount} reflects the number of matching documents AFTER filters are
 * applied, not the collection's total — that way the frontend can render an exact
 * paginator ("page 3 of 42") that matches the current query.
 */
public record PageResponse<T>(List<T> items, long totalCount, int page, int pageSize) {

    public static <T> PageResponse<T> of(List<T> items, long totalCount, int page, int pageSize) {
        return new PageResponse<>(items, totalCount, page, pageSize);
    }
}
