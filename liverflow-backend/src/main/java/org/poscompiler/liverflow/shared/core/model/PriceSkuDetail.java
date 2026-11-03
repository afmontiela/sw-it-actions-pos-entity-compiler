package org.poscompiler.liverflow.shared.core.model;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Read-only domain representation of an individual SKU price document persisted by the
 * {@code worker-prices} parser in {@code prices}.
 */
public record PriceSkuDetail(
        String sku,
        String correlationId,
        boolean active,
        Instant createdAt,
        Instant updatedAt,
        PriceChannelDetail epl,
        PriceChannelDetail eplf) {

    public record PriceChannelDetail(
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
