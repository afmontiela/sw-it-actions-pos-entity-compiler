package org.poscompiler.core.service;

public interface EntityService {
    String process(String inputPath, String xsdPath, String outputDir, boolean shouldPost);
}
