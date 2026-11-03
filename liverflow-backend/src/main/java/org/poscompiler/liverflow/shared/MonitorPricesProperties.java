package org.poscompiler.liverflow.shared;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for reading the external {@code worker-prices} collections
 * ({@code priceBatches} and {@code prices}) from the shared MongoDB database.
 */
@Component
@ConfigurationProperties(prefix = "monitor.prices")
public class MonitorPricesProperties {

    public static final String DEFAULT_BATCHES_COLLECTION = "priceBatches";
    public static final String DEFAULT_ITEMS_COLLECTION = "prices";
    public static final long DEFAULT_NO_CHANGES_GRACE_MS = 15_000L;

    private String batchesCollection = DEFAULT_BATCHES_COLLECTION;
    private String itemsCollection = DEFAULT_ITEMS_COLLECTION;
    private long noChangesGraceMs = DEFAULT_NO_CHANGES_GRACE_MS;

    public String getBatchesCollection() {
        return batchesCollection;
    }

    public void setBatchesCollection(String batchesCollection) {
        this.batchesCollection = (batchesCollection == null || batchesCollection.isBlank())
                ? DEFAULT_BATCHES_COLLECTION
                : batchesCollection;
    }

    public String getItemsCollection() {
        return itemsCollection;
    }

    public void setItemsCollection(String itemsCollection) {
        this.itemsCollection = (itemsCollection == null || itemsCollection.isBlank())
                ? DEFAULT_ITEMS_COLLECTION
                : itemsCollection;
    }

    public long getNoChangesGraceMs() {
        return noChangesGraceMs;
    }

    public void setNoChangesGraceMs(long noChangesGraceMs) {
        this.noChangesGraceMs = noChangesGraceMs > 0 ? noChangesGraceMs : DEFAULT_NO_CHANGES_GRACE_MS;
    }
}
