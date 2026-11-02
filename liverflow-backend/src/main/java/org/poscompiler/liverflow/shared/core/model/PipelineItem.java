package org.poscompiler.liverflow.shared.core.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Core (domain) record of one XML / item produced by the parser and its downstream
 * response(s). Mongo {@code _id} is the natural {@link #fileName} (the XML file name is
 * unique per run and short enough to use as a document key).
 *
 * <p>Isomorphic field-by-field with {@code persistence.model.PipelineItem}, with these
 * boundary translations handled by the Fase 3 mapper:
 *
 * <ul>
 *   <li>{@link Parsed#eventId} and {@link Response#eventId} are 24-char hex {@code String}
 *       here (design D2); the {@code @Document} keeps them as {@code org.bson.types.ObjectId}.</li>
 *   <li>{@link #status} references {@link PipelineItemStatus} (top-level, design D3).</li>
 * </ul>
 *
 * <p>The item exists in one of four well-formed states driven by arrival order of the
 * parse and response events — see {@link PipelineItemStatus}. {@link #responses} is
 * deduplicated by {@link Response#messageId} at the adapter layer; the core records only
 * express the shape.
 */
public record PipelineItem(
        String fileName,
        String correlationId,
        String entity,
        Parsed parsed,
        List<Response> responses,
        Integer responseCount,
        PipelineItemStatus status,
        Instant updatedAt) {

    /**
     * Compact canonical constructor — normalises {@code null} responses to an empty
     * immutable list. {@link #parsed} stays nullable: items in {@link PipelineItemStatus#PARSED_PENDING}
     * have no parsed slot populated yet (response arrived first).
     */
    public PipelineItem {
        if (responses == null) {
            responses = List.of();
        }
    }

    /**
     * Projection of the XML produced by the parser. {@link #data} is a flat map of the
     * domain-relevant fields extracted from the XML — for {@code exchangeRate}, that
     * means {@code fromCurrencyId}, {@code toCurrencyId}, {@code regionId}, {@code buyRate},
     * {@code sellRate}. Entities beyond exrates can extend the map without a schema change.
     *
     * @param eventId hex id of the {@code pipelineEvents} entry for the
     *                {@code WORKER_MESSAGING_REQUEST} event whose payload IS the raw XML
     *                of this item (design D2); {@code null} for legacy docs or for items
     *                still in {@link PipelineItemStatus#PARSED_PENDING}.
     */
    public record Parsed(
            String messageId,
            String moduleName,
            Instant publishedAt,
            Map<String, Object> data,
            String eventId) {
    }

    /**
     * One acknowledgement from the downstream API. {@link #messageId} is the deduplication
     * key at the adapter layer — Pub/Sub re-deliveries never grow the array a second time.
     *
     * @param eventId hex id of the {@code pipelineEvents} entry for the
     *                {@code WORKER_MESSAGING_RESPONSE} event (design D2); {@code null} for
     *                legacy docs. The dedup predicate on {@link #messageId} ensures
     *                re-deliveries never insert a 2nd entry with a different {@code eventId}
     *                for the same logical response.
     */
    public record Response(
            String messageId,
            Instant publishedAt,
            Integer acceptedCount,
            String eventId) {
    }
}
