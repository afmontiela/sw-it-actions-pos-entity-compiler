package org.poscompiler.core.service.impl;

import org.poscompiler.core.service.EntityConverter;
import org.poscompiler.core.service.EntityService;
import org.poscompiler.core.service.XmlPoster;
import org.poscompiler.core.util.PathUtils;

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
        String outputPath = PathUtils.buildTimestampedPath(outputDir, entityPrefix, ".xml");

        converter.convert(inputPath, xsdPath, outputPath);

        if (shouldPost) {
            xmlPoster.post(outputPath);
        }

        return outputPath;
    }
}
