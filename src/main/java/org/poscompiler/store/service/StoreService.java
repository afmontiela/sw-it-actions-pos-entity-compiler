package org.poscompiler.store.service;

public interface StoreService {
    String buildStoresFromTxtToXML(String csvPath, String xsdPath, String outputDir, boolean shouldPost);
}
