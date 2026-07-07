package org.poscompiler.core.service;

@FunctionalInterface
public interface EntityConverter {
    void convert(String inputPath, String xsdPath, String outputPath);
}
