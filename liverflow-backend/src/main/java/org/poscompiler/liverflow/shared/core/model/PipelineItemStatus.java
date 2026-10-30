package org.poscompiler.liverflow.shared.core.model;

/**
 * Status of a {@link PipelineItem} aggregate. Top-level enum (see design D3) with the same
 * four values as {@code persistence.model.PipelineItem.Status}, enabling 1:1 translation
 * via the Fase 3 mapper.
 *
 * <ul>
 *   <li>{@code PARSED} — parse event arrived, no response yet.</li>
 *   <li>{@code PARSED_PENDING} — response arrived first (reordering); the {@code parsed}
 *       slot of the aggregate is {@code null} until the parse catches up.</li>
 *   <li>{@code ACCEPTED} / {@code REJECTED} — both sides are in and the downstream API
 *       either accepted the item or didn't.</li>
 * </ul>
 */
public enum PipelineItemStatus {
    PARSED,
    PARSED_PENDING,
    ACCEPTED,
    REJECTED
}
