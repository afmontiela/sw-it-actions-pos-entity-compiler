package org.poscompiler.liverflow.query.rest;

import org.poscompiler.liverflow.query.core.port.in.QueryPipelineItemUseCase;
import org.poscompiler.liverflow.query.rest.dto.PipelineItemResponse;
import org.poscompiler.liverflow.query.rest.mapper.PipelineItemMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for pipeline items — supports optional {@code ?correlationId=} query param
 * in addition to legacy {@code {fileName:.+}} lookup.
 */
@RestController
@RequestMapping("/api/pipeline/items")
public class PipelineItemsController {

    private final QueryPipelineItemUseCase useCase;

    public PipelineItemsController(QueryPipelineItemUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/{fileName:.+}")
    public PipelineItemResponse detail(
            @PathVariable String fileName,
            @RequestParam(required = false) String correlationId) {
        if (correlationId != null && !correlationId.isBlank()) {
            return useCase.findByCorrelationIdAndFileName(correlationId, fileName)
                    .map(PipelineItemMapper::toResponse)
                    .orElseThrow(() -> PipelineNotFoundException.forItem(fileName));
        }
        return useCase.findById(fileName)
                .map(PipelineItemMapper::toResponse)
                .orElseThrow(() -> PipelineNotFoundException.forItem(fileName));
    }
}
