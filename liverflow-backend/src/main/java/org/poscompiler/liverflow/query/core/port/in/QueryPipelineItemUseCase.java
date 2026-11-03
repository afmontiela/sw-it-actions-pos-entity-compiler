package org.poscompiler.liverflow.query.core.port.in;

import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;

/**
 * Inbound port — look up a {@link PipelineItem} aggregate (by composite
 * {@code correlationId + fileName} or legacy {@code fileName}) and on-demand price batch
 * details / individual SKU prices.
 */
public interface QueryPipelineItemUseCase {

    /**
     * Look up an item by its {@code fileName} (or composite {@code _id}). Empty {@link Optional}
     * when not found — the REST layer translates to {@code 404}.
     */
    Optional<PipelineItem> findById(String fileName);

    /**
     * Look up an item scoped to a specific run ({@code correlationId}) and {@code fileName}.
     */
    Optional<PipelineItem> findByCorrelationIdAndFileName(String correlationId, String fileName);

    /**
     * Look up the raw batch document (including {@code xmlContent}) from {@code priceBatches}
     * for the given {@code correlationId} and {@code fileName}.
     */
    Optional<PriceBatchDetail> findBatchDetail(String correlationId, String fileName);

    /**
     * Resolve the SKUs belonging to a batch item (from {@code pipelineItems.parsed.data.skus}
     * or {@code priceBatches.skus}) and return their individual price documents from {@code prices}.
     */
    List<PriceSkuDetail> findBatchSkus(String correlationId, String fileName);
}
