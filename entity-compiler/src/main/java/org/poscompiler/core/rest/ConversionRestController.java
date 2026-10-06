package org.poscompiler.core.rest;

import org.poscompiler.core.service.EntityService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/**
 * REST endpoint that converts uploaded file content into Enactor XML,
 * reusing the same entity pipelines as the CLI.
 */
@RestController
@RequestMapping("/api/convert")
public class ConversionRestController {

    private final Map<String, EntityService> entityServices;
    private final BundledSchemaProvider schemaProvider;
    private final RestProperties properties;

    public ConversionRestController(Map<String, EntityService> entityServices,
                                    BundledSchemaProvider schemaProvider,
                                    RestProperties properties) {
        this.entityServices = entityServices;
        this.schemaProvider = schemaProvider;
        this.properties = properties;
    }

    @GetMapping
    public Set<String> supportedEntities() {
        return entityServices.keySet();
    }

    @PostMapping("/{entity}")
    public ResponseEntity<String> convert(@PathVariable String entity,
                                          @RequestBody(required = false) byte[] input,
                                          @RequestParam(defaultValue = "false") boolean post) throws IOException {
        EntityService service = entityServices.get(entity);
        if (service == null) {
            return ResponseEntity.notFound().build();
        }
        if (input == null || input.length == 0) {
            return ResponseEntity.badRequest().body("Empty request body: no input file content provided.");
        }

        Path inputFile = Files.createTempFile("poscompiler-" + entity + "-", ".dat");
        Files.write(inputFile, input);

        String outputPath = service.process(
                inputFile.toString(),
                schemaProvider.pathFor(entity),
                properties.getOutputDir(),
                post);

        String xml = Files.readString(Path.of(outputPath), StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_XML)
                .body(xml);
    }
}
