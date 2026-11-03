package org.poscompiler.liverflow.query.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineItemStatus;
import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail.PriceChannelDetail;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort;

class QueryPipelineItemServiceTest {

    private PipelineItemRepositoryPort itemPort;
    private PriceParserReadRepositoryPort priceParserPort;
    private QueryPipelineItemService service;

    @BeforeEach
    void setUp() {
        itemPort = mock(PipelineItemRepositoryPort.class);
        priceParserPort = mock(PriceParserReadRepositoryPort.class);
        service = new QueryPipelineItemService(itemPort, priceParserPort);
    }

    @Test
    void findByCorrelationIdAndFileNameDelegatesToItemPort() {
        PipelineItem item = new PipelineItem(
                "price-batch-0-0.xml",
                "corr-1",
                "prices",
                null,
                List.of(),
                0,
                PipelineItemStatus.PARSED,
                Instant.parse("2026-10-28T17:47:34Z"));
        when(itemPort.findByCorrelationIdAndFileName("corr-1", "price-batch-0-0.xml"))
                .thenReturn(Optional.of(item));

        Optional<PipelineItem> result = service.findByCorrelationIdAndFileName("corr-1", "price-batch-0-0.xml");

        assertThat(result).contains(item);
        verify(itemPort).findByCorrelationIdAndFileName("corr-1", "price-batch-0-0.xml");
    }

    @Test
    void findBatchDetailDelegatesToPriceParserPort() {
        PriceBatchDetail batch = new PriceBatchDetail(
                "corr-1",
                "price-batch-0-0.xml",
                0,
                0,
                "gs://bkt/prices/p.dat",
                2,
                List.of("1033795447", "1033795455"),
                "PUBLISHED",
                Instant.parse("2026-10-28T17:47:34Z"),
                "<Batch/>");
        when(priceParserPort.findBatchByCorrelationIdAndFileName("corr-1", "price-batch-0-0.xml"))
                .thenReturn(Optional.of(batch));

        Optional<PriceBatchDetail> result = service.findBatchDetail("corr-1", "price-batch-0-0.xml");

        assertThat(result).contains(batch);
    }

    @Test
    void findBatchSkusResolvesSkusFromPipelineItemWhenPresent() {
        List<String> skus = List.of("1033795447", "1033795455");
        PipelineItem.Parsed parsed = new PipelineItem.Parsed(
                "msg-1",
                "comerciounificado-pos-worker-prices",
                Instant.parse("2026-10-28T17:47:34Z"),
                Map.of("isBatch", true, "skuCount", 2, "skus", skus),
                "evt-1");
        PipelineItem item = new PipelineItem(
                "price-batch-0-0.xml",
                "corr-1",
                "prices",
                parsed,
                List.of(),
                0,
                PipelineItemStatus.PARSED,
                Instant.parse("2026-10-28T17:47:34Z"));
        when(itemPort.findByCorrelationIdAndFileName("corr-1", "price-batch-0-0.xml"))
                .thenReturn(Optional.of(item));

        PriceSkuDetail sku1 = new PriceSkuDetail(
                "1033795447",
                "corr-1",
                true,
                Instant.parse("2026-10-28T17:47:30Z"),
                Instant.parse("2026-10-29T17:09:30Z"),
                new PriceChannelDetail(new BigDecimal("189900"), "MXN", null, null, "", 5L, "PUBLISHED", null),
                null);
        when(priceParserPort.findSkusBySkuList(skus)).thenReturn(List.of(sku1));

        List<PriceSkuDetail> result = service.findBatchSkus("corr-1", "price-batch-0-0.xml");

        assertThat(result).containsExactly(sku1);
        verify(priceParserPort).findSkusBySkuList(skus);
    }

    @Test
    void findBatchSkusFallsBackToPriceBatchesWhenPipelineItemHasNoSkus() {
        List<String> skus = List.of("1033795463");
        when(itemPort.findByCorrelationIdAndFileName("corr-1", "price-batch-0-0.xml"))
                .thenReturn(Optional.empty());
        PriceBatchDetail batch = new PriceBatchDetail(
                "corr-1",
                "price-batch-0-0.xml",
                0,
                0,
                "gs://bkt/prices/p.dat",
                1,
                skus,
                "PUBLISHED",
                Instant.parse("2026-10-28T17:47:34Z"),
                "<Batch/>");
        when(priceParserPort.findBatchByCorrelationIdAndFileName("corr-1", "price-batch-0-0.xml"))
                .thenReturn(Optional.of(batch));
        PriceSkuDetail skuDetail = new PriceSkuDetail(
                "1033795463",
                "corr-1",
                true,
                null,
                null,
                null,
                null);
        when(priceParserPort.findSkusBySkuList(skus)).thenReturn(List.of(skuDetail));

        List<PriceSkuDetail> result = service.findBatchSkus("corr-1", "price-batch-0-0.xml");

        assertThat(result).containsExactly(skuDetail);
    }
}
