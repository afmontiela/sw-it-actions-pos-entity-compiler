package org.poscompiler.liverflow.ingestion.infra;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import org.bson.Document;
import org.bson.types.Decimal128;
import org.poscompiler.liverflow.shared.MonitorPricesProperties;
import org.poscompiler.liverflow.shared.core.model.PriceBatchDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail;
import org.poscompiler.liverflow.shared.core.model.PriceSkuDetail.PriceChannelDetail;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

/**
 * Read-only MongoDB adapter for {@link PriceParserReadRepositoryPort}. Queries the
 * {@code priceBatches} and {@code prices} collections written by {@code worker-prices}
 * without duplicating XML payloads or SKU documents into monitor collections.
 */
@Repository
public class MongoPriceParserReadRepositoryAdapter implements PriceParserReadRepositoryPort {

    private final MongoTemplate mongoTemplate;
    private final MonitorPricesProperties properties;

    public MongoPriceParserReadRepositoryAdapter(
            MongoTemplate mongoTemplate,
            MonitorPricesProperties properties) {
        this.mongoTemplate = mongoTemplate;
        this.properties = properties;
    }

    @Override
    public Optional<PriceBatchDetail> findBatchByCorrelationIdAndFileName(
            String correlationId,
            String enactorFileName) {
        if (correlationId == null || correlationId.isBlank()
                || enactorFileName == null || enactorFileName.isBlank()) {
            return Optional.empty();
        }
        Query query = Query.query(Criteria.where("correlationId").is(correlationId)
                .and("enactorFileName").is(enactorFileName));
        Document doc = mongoTemplate.findOne(query, Document.class, properties.getBatchesCollection());
        return Optional.ofNullable(doc).map(MongoPriceParserReadRepositoryAdapter::toBatchDetail);
    }

    @Override
    public List<PriceBatchSummary> findBatchesByCorrelationId(String correlationId) {
        if (correlationId == null || correlationId.isBlank()) {
            return List.of();
        }
        Query query = Query.query(Criteria.where("correlationId").is(correlationId))
                .with(Sort.by(Sort.Order.asc("chunkIndex"), Sort.Order.asc("batchSeq")));
        query.fields().exclude("xmlContent");
        List<Document> docs = mongoTemplate.find(query, Document.class, properties.getBatchesCollection());
        if (docs == null || docs.isEmpty()) {
            return List.of();
        }
        return docs.stream()
                .map(MongoPriceParserReadRepositoryAdapter::toBatchSummary)
                .toList();
    }

    @Override
    public long countModifiedSkusByCorrelationId(String correlationId) {
        if (correlationId == null || correlationId.isBlank()) {
            return 0L;
        }
        Query query = Query.query(Criteria.where("correlationId").is(correlationId));
        return mongoTemplate.count(query, properties.getItemsCollection());
    }

    @Override
    public List<PriceSkuDetail> findSkusBySkuList(List<String> skus) {
        if (skus == null || skus.isEmpty()) {
            return List.of();
        }
        Query query = Query.query(Criteria.where("sku").in(skus));
        List<Document> docs = mongoTemplate.find(query, Document.class, properties.getItemsCollection());
        if (docs == null || docs.isEmpty()) {
            return List.of();
        }
        return docs.stream()
                .map(MongoPriceParserReadRepositoryAdapter::toSkuDetail)
                .toList();
    }

    static PriceBatchSummary toBatchSummary(Document doc) {
        return new PriceBatchSummary(
                doc.getString("correlationId"),
                doc.getString("enactorFileName"),
                doc.getString("batchKey"),
                doc.getString("filePath"),
                toInteger(doc.get("chunkIndex")),
                toInteger(doc.get("batchSeq")),
                toInteger(doc.get("skuCount")),
                toStringList(doc.get("skus")),
                doc.getString("publishStatus"),
                toInstant(doc.get("publishedAt")),
                toInstant(doc.get("createdAt")));
    }

    static PriceBatchDetail toBatchDetail(Document doc) {
        return new PriceBatchDetail(
                doc.getString("correlationId"),
                doc.getString("enactorFileName"),
                toInteger(doc.get("batchSeq")),
                toInteger(doc.get("chunkIndex")),
                doc.getString("filePath"),
                toInteger(doc.get("skuCount")),
                toStringList(doc.get("skus")),
                doc.getString("publishStatus"),
                toInstant(doc.get("publishedAt")),
                doc.getString("xmlContent"),
                doc.getString("batchKey"));
    }

    static PriceSkuDetail toSkuDetail(Document doc) {
        Object rawEpl = doc.get("epl");
        Object rawEplf = doc.get("eplf");
        return new PriceSkuDetail(
                doc.getString("sku"),
                doc.getString("correlationId"),
                Boolean.TRUE.equals(doc.getBoolean("active")),
                toInstant(doc.get("createdAt")),
                toInstant(doc.get("updatedAt")),
                rawEpl instanceof Document eplDoc ? toChannelDetail(eplDoc) : null,
                rawEplf instanceof Document eplfDoc ? toChannelDetail(eplfDoc) : null);
    }

    private static PriceChannelDetail toChannelDetail(Document doc) {
        Object rawPubInfo = doc.get("publicationInfo");
        Document pubInfo = rawPubInfo instanceof Document d ? d : null;
        String publicationState = pubInfo != null
                ? pubInfo.getString("publicationState")
                : doc.getString("publicationState");
        Instant publishedAt = pubInfo != null
                ? toInstant(pubInfo.get("publishedAt"))
                : toInstant(doc.get("publishedAt"));

        return new PriceChannelDetail(
                toBigDecimal(doc.get("priceCents")),
                doc.getString("currencyId"),
                toInstant(doc.get("startDate")),
                toInstant(doc.get("endDate")),
                doc.getString("priceContext"),
                toLong(doc.get("revision")),
                publicationState,
                publishedAt);
    }

    private static BigDecimal toBigDecimal(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Decimal128 dec) {
            return dec.bigDecimalValue();
        }
        if (raw instanceof BigDecimal bd) {
            return bd;
        }
        if (raw instanceof Number num) {
            return BigDecimal.valueOf(num.doubleValue());
        }
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return new BigDecimal(s);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Instant toInstant(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Date date) {
            return date.toInstant();
        }
        if (raw instanceof Instant instant) {
            return instant;
        }
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return Instant.parse(s);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private static Integer toInteger(Object raw) {
        if (raw instanceof Number num) {
            return num.intValue();
        }
        return null;
    }

    private static Long toLong(Object raw) {
        if (raw instanceof Number num) {
            return num.longValue();
        }
        return null;
    }

    private static List<String> toStringList(Object raw) {
        if (raw instanceof Collection<?> col) {
            List<String> list = new ArrayList<>(col.size());
            for (Object item : col) {
                if (item != null) {
                    list.add(String.valueOf(item));
                }
            }
            return List.copyOf(list);
        }
        return List.of();
    }
}
