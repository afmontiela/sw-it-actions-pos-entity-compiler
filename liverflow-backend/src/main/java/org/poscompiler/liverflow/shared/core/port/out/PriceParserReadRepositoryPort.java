package org.poscompiler.liverflow.shared.core.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;

/**
 * Outbound read-only port for querying the {@code priceBatches} and {@code prices}
 * collections written by the {@code worker-prices} parser service.
 */
public interface PriceParserReadRepositoryPort {

    /**
     * Lightweight summary of a price batch document in {@code priceBatches}
     * (without {@code xmlContent}) used for correlation-level reconciliation and listing.
     */
    record PriceBatchSummary(
            String correlationId,
            String fileName,
            String batchKey,
            String filePath,
            Integer chunkIndex,
            Integer batchSeq,
            Integer skuCount,
            List<String> skus,
            String publishStatus,
            Instant publishedAt,
            Instant createdAt) {
    }

    Optional<PriceBatchDetail> findBatchByCorrelationIdAndFileName(
            String correlationId,
            String enactorFileName);

    List<PriceSkuDetail> findSkusBySkuList(List<String> skus);

    default List<PriceBatchSummary> findBatchesByCorrelationId(String correlationId) {
        return List.of();
    }

    default long countModifiedSkusByCorrelationId(String correlationId) {
        return 0L;
    }
}
