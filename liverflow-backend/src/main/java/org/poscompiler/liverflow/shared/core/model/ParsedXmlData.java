package org.poscompiler.liverflow.shared.core.model;

import java.util.Map;

/**
 * Core (domain) record of the parsed XML payload of a {@code WORKER_MESSAGING_REQUEST}
 * event. {@link #entity} is the stripped root element name of the XML (e.g. {@code
 * "exchangeRate"}) and is promoted to the item's {@code entity} field so it is queryable
 * without having to reach into {@link #data}.
 *
 * <p>{@link #data} is a flat map of the domain-relevant fields extracted from the XML —
 * today only {@code fromCurrencyId} / {@code toCurrencyId} / {@code regionId} /
 * {@code buyRate} / {@code sellRate} for exrates. Entities beyond exrates can extend the
 * map without a schema change.
 *
 * <p>Parsing (DocumentBuilderFactory) lives in the adapter per design D9. The projection
 * consumes this as an {@code Optional} slot of {@link
 * org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionContext}; an empty optional
 * signals "payload was empty / hex-fallback / malformed" and routes to a NoOp result.
 */
public record ParsedXmlData(String entity, Map<String, Object> data) {

    /**
     * Compact canonical constructor — normalises {@code null} {@link #data} to the empty
     * immutable map so downstream reads never have to guard. {@link #entity} stays
     * nullable: an XML with no root element yields an empty tuple with {@code entity ==
     * null}.
     */
    public ParsedXmlData {
        if (data == null) {
            data = Map.of();
        }
    }
}
