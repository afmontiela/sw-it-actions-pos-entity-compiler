package org.poscompiler.liverflow.query.rest.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * REST projection of an individual SKU price document from {@code prices}.
 */
public record PriceSkuDetailResponse(
        String sku,
        String correlationId,
        boolean active,
        Instant createdAt,
        Instant updatedAt,
        PriceChannelDetailResponse epl,
        PriceChannelDetailResponse eplf) {

    public record PriceChannelDetailResponse(
            BigDecimal priceCents,
            String currencyId,
            Instant startDate,
            Instant endDate,
            String priceContext,
            Long revision,
            String publicationState,
            Instant publishedAt) {
    }
}
