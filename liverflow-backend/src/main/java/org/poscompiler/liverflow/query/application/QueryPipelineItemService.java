package org.poscompiler.liverflow.query.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.query.core.port.in.QueryPipelineItemUseCase;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Application service — implements {@link QueryPipelineItemUseCase}, delegating item
 * lookups to {@link PipelineItemRepositoryPort} and on-demand price batch/SKU reads to
 * {@link PriceParserReadRepositoryPort}.
 */
@Service
public class QueryPipelineItemService implements QueryPipelineItemUseCase {

    private final PipelineItemRepositoryPort itemPort;
    private final PriceParserReadRepositoryPort priceParserPort;

    @Autowired
    public QueryPipelineItemService(
            PipelineItemRepositoryPort itemPort,
            PriceParserReadRepositoryPort priceParserPort) {
        this.itemPort = itemPort;
        this.priceParserPort = priceParserPort;
    }

    public QueryPipelineItemService(PipelineItemRepositoryPort itemPort) {
        this(itemPort, null);
    }

    @Override
    public Optional<PipelineItem> findById(String fileName) {
        return itemPort.findById(fileName);
    }

    @Override
    public Optional<PipelineItem> findByCorrelationIdAndFileName(String correlationId, String fileName) {
        return itemPort.findByCorrelationIdAndFileName(correlationId, fileName);
    }

    @Override
    public Optional<PriceBatchDetail> findBatchDetail(String correlationId, String fileName) {
        if (priceParserPort == null) {
            return Optional.empty();
        }
        return priceParserPort.findBatchByCorrelationIdAndFileName(correlationId, fileName);
    }

    @Override
    public List<PriceSkuDetail> findBatchSkus(String correlationId, String fileName) {
        if (priceParserPort == null) {
            return List.of();
        }
        List<String> skus = extractSkusFromPipelineItem(correlationId, fileName);
        if (skus.isEmpty()) {
            skus = priceParserPort.findBatchByCorrelationIdAndFileName(correlationId, fileName)
                    .map(PriceBatchDetail::skus)
                    .orElse(List.of());
        }
        if (skus == null || skus.isEmpty()) {
            return List.of();
        }
        return priceParserPort.findSkusBySkuList(skus);
    }

    private List<String> extractSkusFromPipelineItem(String correlationId, String fileName) {
        Optional<PipelineItem> itemOpt = itemPort.findByCorrelationIdAndFileName(correlationId, fileName);
        if (itemOpt.isEmpty() || itemOpt.get().parsed() == null || itemOpt.get().parsed().data() == null) {
            return List.of();
        }
        Object rawSkus = itemOpt.get().parsed().data().get("skus");
        if (rawSkus instanceof Collection<?> col && !col.isEmpty()) {
            List<String> result = new ArrayList<>(col.size());
            for (Object elem : col) {
                if (elem != null && !String.valueOf(elem).isBlank()) {
                    result.add(String.valueOf(elem));
                }
            }
            return List.copyOf(result);
        }
        return List.of();
    }
}
