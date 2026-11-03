package org.poscompiler.liverflow.shared.core.model;

import java.time.Instant;
import java.util.List;

/**
 * Read-only domain representation of a price batch document persisted by the
 * {@code worker-prices} parser in {@code priceBatches}.
 */
public record PriceBatchDetail(
        String correlationId,
        String enactorFileName,
        Integer batchSeq,
        Integer chunkIndex,
        String filePath,
        Integer skuCount,
        List<String> skus,
        String publishStatus,
        Instant publishedAt,
        String xmlContent,
        String batchKey) {

    public PriceBatchDetail(
            String correlationId,
            String enactorFileName,
            Integer batchSeq,
            Integer chunkIndex,
            String filePath,
            Integer skuCount,
            List<String> skus,
            String publishStatus,
            Instant publishedAt,
            String xmlContent) {
        this(
                correlationId,
                enactorFileName,
                batchSeq,
                chunkIndex,
                filePath,
                skuCount,
                skus,
                publishStatus,
                publishedAt,
                xmlContent,
                null);
    }

    public String fileName() {
        return enactorFileName;
    }
}
