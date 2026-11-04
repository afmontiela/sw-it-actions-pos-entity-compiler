package org.poscompiler.liverflow.shared.core.model;

import java.time.Instant;
import java.util.Map;

/**
 * Core (domain) record of a single Pub/Sub message consumed by the monitor. Isomorphic to
 * {@code persistence.model.PipelineEvent} (the {@code @Document}) field-by-field, with two
 * boundary translations handled by the Fase 3 mapper:
 *
 * <ul>
 *   <li>{@link #id} is a 24-char hex {@code String} here (design D2); the {@code @Document}
 *       keeps it as {@code org.bson.types.ObjectId} because Mongo demands it.</li>
 *   <li>{@link #stage} references the core enum ({@code core.model.PipelineStage}), not the
 *       persistence copy.</li>
 * </ul>
 *
 * <p>Appends to this collection are idempotent at the adapter layer by {@code (listener,
 * messageId)} — see {@code core.port.out.PipelineEventRepositoryPort#append}. The domain
 * expresses the contract; the adapter enforces it.
 *
 * <p>All fields are nullable except where the business flow guarantees presence. In
 * particular, {@link #id} is {@code null} until the adapter persists the event; callers
 * building a fresh event for append pass {@code null} and read back the assigned hex id
 * from the returned instance.
 */
public record PipelineEvent(
        String id,
        String listener,
        PipelineStage stage,
        String messageId,
        String correlationId,
        String fileName,
        String moduleName,
        Map<String, String> attributes,
        String payloadRaw,
        Instant publishTime,
        Instant receivedAt,
        Instant republishedAt,
        String republishedMessageId,
        Integer republishCount) {

    public PipelineEvent(
            String id,
            String listener,
            PipelineStage stage,
            String messageId,
            String correlationId,
            String fileName,
            String moduleName,
            Map<String, String> attributes,
            String payloadRaw,
            Instant publishTime,
            Instant receivedAt) {
        this(id, listener, stage, messageId, correlationId, fileName, moduleName,
                attributes, payloadRaw, publishTime, receivedAt, null, null, 0);
    }
}
