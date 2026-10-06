package org.poscompiler.core.rest;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Copies the bundled XSD schemas from the classpath into a runtime directory
 * and resolves the schema path for a given entity. The JAXB marshaller only
 * accepts filesystem paths, so the resources must be materialized at startup.
 */
public class BundledSchemaProvider {

    private static final Map<String, String> ENTITY_SCHEMAS = new LinkedHashMap<>();

    static {
        ENTITY_SCHEMAS.put("user", "user-schema.xsd");
        ENTITY_SCHEMAS.put("store", "store-schema.xsd");
        ENTITY_SCHEMAS.put("exchangerate", "exchangerate-schema.xsd");
        ENTITY_SCHEMAS.put("commercialhierarchy", "commercialhierarchy-schema.xsd");
        ENTITY_SCHEMAS.put("letters", "letters-schema.xsd");
        ENTITY_SCHEMAS.put("employee", "employee-schema.xsd");
        ENTITY_SCHEMAS.put("subbrand", "brand-schema.xsd");
    }

    private final Map<String, String> resolvedPaths = new LinkedHashMap<>();

    public BundledSchemaProvider(Path schemaDir) {
        try {
            Files.createDirectories(schemaDir);
            for (Map.Entry<String, String> entry : ENTITY_SCHEMAS.entrySet()) {
                resolvedPaths.put(entry.getKey(), copyToFile(schemaDir, entry.getValue()));
            }
        } catch (IOException e) {
            throw new IllegalStateException("Unable to prepare bundled schemas in " + schemaDir, e);
        }
    }

    private String copyToFile(Path schemaDir, String resourceName) throws IOException {
        Path target = schemaDir.resolve(resourceName);
        if (!Files.exists(target)) {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream("schema/" + resourceName)) {
                if (in == null) {
                    throw new IllegalStateException("Bundled schema not found: schema/" + resourceName);
                }
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return target.toString();
    }

    public String pathFor(String entity) {
        return resolvedPaths.get(entity);
    }
}
