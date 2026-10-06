package org.poscompiler.core.service;

/**
 * Functional interface for converting an input file (CSV or TXT) into an XML output.
 * <p>Each entity type provides its own implementation, assembled as a Spring bean
 * in the {@code org.poscompiler.core.config} package.</p>
 */
@FunctionalInterface
public interface EntityConverter {
    void convert(String inputPath, String xsdPath, String outputPath);
}
