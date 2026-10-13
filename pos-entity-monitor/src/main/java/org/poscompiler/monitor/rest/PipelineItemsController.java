package org.poscompiler.monitor.rest;

import org.poscompiler.monitor.persistence.PipelineItemRepository;
import org.poscompiler.monitor.rest.dto.PipelineItemResponse;
import org.poscompiler.monitor.rest.mapper.PipelineItemMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for pipeline items — a single detail-only path.
 *
 * <p>The {@code {fileName:.+}} regex is REQUIRED: Spring's default path variable regex
 * is {@code [^/]+} but internally the servlet dispatcher strips file extensions when
 * content negotiation is enabled, which would turn {@code exchangeRate-abc.xml} into
 * {@code exchangeRate-abc}. With {@code :.+} the whole trailing segment is captured,
 * including the extension — exactly what we need because {@code fileName} is the natural
 * {@code _id} of the document and must round-trip unchanged.
 */
@RestController
@RequestMapping("/api/pipeline/items")
public class PipelineItemsController {

    private final PipelineItemRepository repository;

    public PipelineItemsController(PipelineItemRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/{fileName:.+}")
    public PipelineItemResponse detail(@PathVariable String fileName) {
        return repository.findById(fileName)
                .map(PipelineItemMapper::toResponse)
                .orElseThrow(() -> PipelineNotFoundException.forItem(fileName));
    }
}
