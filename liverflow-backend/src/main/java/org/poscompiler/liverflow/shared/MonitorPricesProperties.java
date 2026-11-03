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

    private String batchesCollection = DEFAULT_BATCHES_COLLECTION;
    private String itemsCollection = DEFAULT_ITEMS_COLLECTION;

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
}
