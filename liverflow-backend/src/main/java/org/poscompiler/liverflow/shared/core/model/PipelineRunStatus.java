package org.poscompiler.liverflow.shared.core.model;

/**
 * Status of a {@link PipelineRun} aggregate. Top-level enum (not nested in {@code PipelineRun})
 * so that port signatures reference {@code PipelineRunStatus} directly without pulling in
 * the aggregate root — see design D3.
 *
 * <p>Values and ordering mirror {@code persistence.model.PipelineRun.Status} byte-exact;
 * the mapper (Fase 3) is a 1:1 translation by name.
 *
 * <p>The state transitions, driven by counters and event arrival ordering, live in
 * {@code core.service.PipelineProjection} (Fase 2). This enum is intentionally pure data.
 */
public enum PipelineRunStatus {
    UPLOADED,
    DISPATCHED,
    IN_PROGRESS,
    COMPLETED,
    PARTIAL,
    STALLED,
    CONTROL_MISMATCH
}
