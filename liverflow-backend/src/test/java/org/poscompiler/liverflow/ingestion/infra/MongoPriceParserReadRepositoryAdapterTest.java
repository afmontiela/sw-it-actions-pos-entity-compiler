package org.poscompiler.liverflow.ingestion.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import org.bson.Document;
import org.bson.types.Decimal128;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.MonitorPricesProperties;
import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort.PriceBatchSummary;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class MongoPriceParserReadRepositoryAdapterTest {

    private MongoTemplate mongoTemplate;
    private MonitorPricesProperties properties;
    private MongoPriceParserReadRepositoryAdapter adapter;

    @BeforeEach
    void setUp() {
        mongoTemplate = mock(MongoTemplate.class);
        properties = new MonitorPricesProperties();
        adapter = new MongoPriceParserReadRepositoryAdapter(mongoTemplate, properties);
    }

    @Test
    void mapsPriceBatchDocumentFromMongo() {
        Date publishedDate = Date.from(Instant.parse("2026-10-28T17:47:34.410Z"));
        Document batchDoc = new Document()
                .append("batchSeq", 0)
                .append("correlationId", "230ce167-de50-4993-95c1-8cb7c0bb33ff")
                .append("filePath", "gs://crp-dev-sis-posbcs-bkt01/prices/precios_liverpool_normal.dat")
                .append("chunkIndex", 0)
                .append("batchKey", "gs://crp-dev-sis-posbcs-bkt01/prices/precios_liverpool_normal.dat#chunk0#230ce167#0")
                .append("enactorFileName", "price-batch-0-0.xml")
                .append("publishStatus", "PUBLISHED")
                .append("publishedAt", publishedDate)
                .append("skuCount", 3)
                .append("skus", List.of("1033795447", "1033795455", "1033795463"))
                .append("xmlContent", "<?xml version=\"1.0\"?><Batch/>");

        when(mongoTemplate.findOne(any(Query.class), eq(Document.class), eq("priceBatches")))
                .thenReturn(batchDoc);

        Optional<PriceBatchDetail> result = adapter.findBatchByCorrelationIdAndFileName(
                "230ce167-de50-4993-95c1-8cb7c0bb33ff", "price-batch-0-0.xml");

        assertThat(result).isPresent();
        PriceBatchDetail detail = result.get();
        assertThat(detail.correlationId()).isEqualTo("230ce167-de50-4993-95c1-8cb7c0bb33ff");
        assertThat(detail.enactorFileName()).isEqualTo("price-batch-0-0.xml");
        assertThat(detail.skuCount()).isEqualTo(3);
        assertThat(detail.skus()).containsExactly("1033795447", "1033795455", "1033795463");
        assertThat(detail.xmlContent()).isEqualTo("<?xml version=\"1.0\"?><Batch/>");
        assertThat(detail.publishedAt()).isEqualTo(Instant.parse("2026-10-28T17:47:34.410Z"));
    }

    @Test
    void findsBatchesByCorrelationIdWithoutXmlContentAndCountsModifiedSkus() {
        Date publishedDate = Date.from(Instant.parse("2026-10-28T17:47:34.410Z"));
        Date createdDate = Date.from(Instant.parse("2026-10-28T17:47:34.000Z"));
        Document batchDoc = new Document()
                .append("batchSeq", 0)
                .append("correlationId", "230ce167-de50-4993-95c1-8cb7c0bb33ff")
                .append("filePath", "gs://crp-dev-sis-posbcs-bkt01/prices/precios_liverpool_normal.dat")
                .append("chunkIndex", 0)
                .append("batchKey", "gs://crp-dev-sis-posbcs-bkt01/prices/precios_liverpool_normal.dat#chunk0#230ce167#0")
                .append("enactorFileName", "price-batch-0-0.xml")
                .append("publishStatus", "PUBLISHED")
                .append("publishedAt", publishedDate)
                .append("createdAt", createdDate)
                .append("skuCount", 2)
                .append("skus", List.of("1033795447", "1033795455"));

        when(mongoTemplate.find(any(Query.class), eq(Document.class), eq("priceBatches")))
                .thenReturn(List.of(batchDoc));
        when(mongoTemplate.count(any(Query.class), eq("prices")))
                .thenReturn(2L);

        List<PriceBatchSummary> batches = adapter.findBatchesByCorrelationId(
                "230ce167-de50-4993-95c1-8cb7c0bb33ff");
        long modifiedCount = adapter.countModifiedSkusByCorrelationId(
                "230ce167-de50-4993-95c1-8cb7c0bb33ff");

        assertThat(batches).hasSize(1);
        PriceBatchSummary summary = batches.get(0);
        assertThat(summary.correlationId()).isEqualTo("230ce167-de50-4993-95c1-8cb7c0bb33ff");
        assertThat(summary.fileName()).isEqualTo("price-batch-0-0.xml");
        assertThat(summary.chunkIndex()).isEqualTo(0);
        assertThat(summary.batchSeq()).isEqualTo(0);
        assertThat(summary.skuCount()).isEqualTo(2);
        assertThat(summary.skus()).containsExactly("1033795447", "1033795455");
        assertThat(summary.publishedAt()).isEqualTo(Instant.parse("2026-10-28T17:47:34.410Z"));
        assertThat(summary.createdAt()).isEqualTo(Instant.parse("2026-10-28T17:47:34.000Z"));
        assertThat(modifiedCount).isEqualTo(2L);
        assertThat(properties.getNoChangesGraceMs()).isEqualTo(15_000L);
    }

    @Test
    void mapsPriceSkuDocumentWithDecimal128AndNestedPublicationInfo() {
        Document eplDoc = new Document()
                .append("priceCents", new Decimal128(new BigDecimal("189900")))
                .append("currencyId", "MXN")
                .append("startDate", Date.from(Instant.parse("2026-10-28T00:00:00Z")))
                .append("endDate", null)
                .append("priceContext", "")
                .append("revision", 5L)
                .append("publicationInfo", new Document()
                        .append("publicationState", "PUBLISHED")
                        .append("publishedAt", Date.from(Instant.parse("2026-10-29T17:09:30.608Z"))));

        Document eplfDoc = new Document()
                .append("priceCents", new Decimal128(new BigDecimal("176803")))
                .append("currencyId", "MXN")
                .append("startDate", Date.from(Instant.parse("2026-10-28T00:00:00Z")))
                .append("endDate", null)
                .append("priceContext", "")
                .append("revision", 5L)
                .append("publicationInfo", new Document()
                        .append("publicationState", "PUBLISHED")
                        .append("publishedAt", Date.from(Instant.parse("2026-10-29T17:09:30.715Z"))));

        Document skuDoc = new Document()
                .append("sku", "1033795447")
                .append("active", true)
                .append("correlationId", "d8b44e30-ce30-4ce8-b372-cfc7cc453c87")
                .append("createdAt", Date.from(Instant.parse("2026-10-28T17:47:30.531Z")))
                .append("updatedAt", Date.from(Instant.parse("2026-10-29T17:09:30.715Z")))
                .append("epl", eplDoc)
                .append("eplf", eplfDoc);

        when(mongoTemplate.find(any(Query.class), eq(Document.class), eq("prices")))
                .thenReturn(List.of(skuDoc));

        List<PriceSkuDetail> skus = adapter.findSkusBySkuList(List.of("1033795447"));

        assertThat(skus).hasSize(1);
        PriceSkuDetail sku = skus.get(0);
        assertThat(sku.sku()).isEqualTo("1033795447");
        assertThat(sku.active()).isTrue();
        assertThat(sku.epl().priceCents()).isEqualByComparingTo("189900");
        assertThat(sku.epl().currencyId()).isEqualTo("MXN");
        assertThat(sku.epl().revision()).isEqualTo(5L);
        assertThat(sku.epl().publicationState()).isEqualTo("PUBLISHED");
        assertThat(sku.eplf().priceCents()).isEqualByComparingTo("176803");
    }
}
