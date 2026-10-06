package org.poscompiler.core.rest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Configuration values for the REST layer. Ensures the configured output
 * directory exists at startup so marshalling never fails on a missing folder.
 */
public class RestProperties {

    private final Path outputDir;

    private RestProperties(Path outputDir) {
        this.outputDir = outputDir;
    }

    public static RestProperties create(String outputDir) {
        try {
            Files.createDirectories(Path.of(outputDir));
        } catch (IOException e) {
            throw new IllegalStateException("Unable to create output directory: " + outputDir, e);
        }
        return new RestProperties(Path.of(outputDir));
    }

    public String getOutputDir() {
        return outputDir.toString();
    }
}
