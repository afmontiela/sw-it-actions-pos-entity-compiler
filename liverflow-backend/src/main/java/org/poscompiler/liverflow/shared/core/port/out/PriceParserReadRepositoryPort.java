package org.poscompiler.liverflow.shared.core.port.out;

import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;

/**
 * Outbound read-only port for querying the {@code priceBatches} and {@code prices}
 * collections written by the {@code worker-prices} parser service.
 */
public interface PriceParserReadRepositoryPort {

    Optional<PriceBatchDetail> findBatchByCorrelationIdAndFileName(
            String correlationId,
            String enactorFileName);

    List<PriceSkuDetail> findSkusBySkuList(List<String> skus);
}
