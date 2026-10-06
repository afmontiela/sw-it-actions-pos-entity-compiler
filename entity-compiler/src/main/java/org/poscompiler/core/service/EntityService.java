package org.poscompiler.core.service;

/**
 * Service interface for processing entities through a full conversion pipeline.
 * <p>Implementations orchestrate the conversion and optional HTTP posting
 * of the generated XML to the Enactor API.</p>
 */
public interface EntityService {
    String process(String inputPath, String xsdPath, String outputDir, boolean shouldPost);
}
