package org.poscompiler.core.service.impl;

import org.poscompiler.core.service.EntityConverter;
import org.poscompiler.core.service.EntityService;
import org.poscompiler.core.service.XmlPoster;
import org.poscompiler.core.util.PathUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Standard implementation of {@link EntityService}.
 * <p>Delegates conversion to an {@link EntityConverter} and optionally posts the result
 * via {@link XmlPoster}. The output path is built with a timestamped file name
 * using {@link org.poscompiler.core.util.PathUtils#buildTimestampedPath}.</p>
 */
public class EntityServiceImpl implements EntityService {

    private final EntityConverter converter;
    private final XmlPoster xmlPoster;
    private final String entityPrefix;

    public EntityServiceImpl(EntityConverter converter, XmlPoster xmlPoster, String entityPrefix) {
        this.converter = converter;
        this.xmlPoster = xmlPoster;
        this.entityPrefix = entityPrefix;
    }

    @Override
    public String process(String inputPath, String xsdPath, String outputDir, boolean shouldPost) {
        createOutputDir(outputDir);
        String outputPath = PathUtils.buildTimestampedPath(outputDir, entityPrefix, ".xml");

        converter.convert(inputPath, xsdPath, outputPath);

        if (shouldPost) {
            xmlPoster.post(outputPath);
        }

        return outputPath;
    }

    /**
     * Ensures the output directory exists before writing, so the CLI does not
     * fail with FileNotFoundException when the directory (or its subfolder)
     * was not created in advance.
     */
    private void createOutputDir(String outputDir) {
        if (outputDir == null || outputDir.isBlank()) {
            return;
        }
        try {
            Files.createDirectories(Paths.get(outputDir));
        } catch (IOException e) {
            throw new IllegalStateException("Unable to create output directory: " + outputDir, e);
        }
    }
}
