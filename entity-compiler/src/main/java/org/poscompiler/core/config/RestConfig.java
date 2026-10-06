package org.poscompiler.core.config;

import org.poscompiler.core.rest.BundledSchemaProvider;
import org.poscompiler.core.rest.RestProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/**
 * Spring wiring for the REST layer: bundled schema resolution and
 * the output directory used when converting uploaded content.
 */
@Configuration
public class RestConfig {

    @Bean
    public BundledSchemaProvider bundledSchemaProvider(@Value("${app.schema.dir:./schema}") String schemaDir) {
        return new BundledSchemaProvider(Path.of(schemaDir));
    }

    @Bean
    public RestProperties restProperties(@Value("${app.output.dir:./output}") String outputDir) {
        return RestProperties.create(outputDir);
    }
}
