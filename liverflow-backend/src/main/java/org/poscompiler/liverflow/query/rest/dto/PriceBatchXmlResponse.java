package org.poscompiler.liverflow.query.rest.dto;

import java.time.Instant;
import java.util.List;

/**
 * REST projection of a {@code priceBatches} document fetched on-demand.
 */
public record PriceBatchXmlResponse(
        String correlationId,
        String fileName,
        String enactorFileName,
        String batchKey,
        Integer batchSeq,
        Integer chunkIndex,
        String filePath,
        Integer skuCount,
        List<String> skus,
        String publishStatus,
        Instant publishedAt,
        String xmlContent) {
}
