package org.poscompiler.liverflow.shared.core.model;

/**
 * Identifies which counter of a {@link PipelineRun.Counters} record is the target of an
 * atomic increment operation on the persistence port
 * {@link org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort#incrementCounter}.
 *
 * <p>The enum is intentionally free of any Mongo path knowledge: callers in the core
 * (projection + service) speak domain language ({@code PARSED}, {@code RESPONDED}, ...)
 * and the Mongo adapter maps the enum to the physical path ({@code counters.parsed},
 * {@code counters.responded}, ...) at the write boundary. Keeping the mapping in infra
 * preserves the Fase 1 guard {@code CoreNoFrameworkImportsTest} — no Spring/Mongo imports
 * leak into {@code core/*}.
 *
 * <p>Order mirrors the counter semantics of a happy-path run: the orchestrator seeds
 * {@link #EXPECTED_ITEMS} on insert, each parser output bumps {@link #PARSED}, each
 * downstream response bumps {@link #RESPONDED} and (if the response accepted the XML)
 * {@link #ACCEPTED}, while Dead-Letter Queue messages bump {@link #DLQ}.
 */
public enum PipelineRunCounter {
    EXPECTED_ITEMS,
    PARSED,
    RESPONDED,
    ACCEPTED,
    DLQ
}
