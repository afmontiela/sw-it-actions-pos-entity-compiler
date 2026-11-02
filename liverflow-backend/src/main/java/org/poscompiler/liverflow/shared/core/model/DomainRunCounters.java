package org.poscompiler.liverflow.shared.core.model;

/**
 * Aggregated run counters by high-level bucket for a domain card:
 * <ul>
 *   <li>{@code inProgress}: {@code UPLOADED + DISPATCHED + IN_PROGRESS}</li>
 *   <li>{@code completed}: {@code COMPLETED}</li>
 *   <li>{@code failed}: {@code PARTIAL + STALLED}</li>
 *   <li>{@code total}: {@code inProgress + completed + failed}</li>
 * </ul>
 */
public record DomainRunCounters(
        long inProgress,
        long completed,
        long failed,
        long total) {

    public static final DomainRunCounters ZERO = new DomainRunCounters(0L, 0L, 0L, 0L);
}
