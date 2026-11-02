package org.poscompiler.liverflow.shared.core.model;

/**
 * One grouped bucket returned by the repository aggregation over {@code pipelineRuns}
 * ({@code $group} by {@code entity} and {@code status}). {@code entity} may be
 * {@code null} for legacy documents or runs in the reordering window prior to the
 * orchestrator event.
 */
public record EntityStatusCount(
        String entity,
        PipelineRunStatus status,
        long count) {
}
