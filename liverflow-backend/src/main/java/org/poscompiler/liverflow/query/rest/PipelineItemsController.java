package org.poscompiler.liverflow.query.rest;
import org.poscompiler.liverflow.shared.PipelineRestProperties;


import org.poscompiler.liverflow.query.core.port.in.QueryPipelineItemUseCase;
import org.poscompiler.liverflow.query.rest.dto.PipelineItemResponse;
import org.poscompiler.liverflow.query.rest.mapper.PipelineItemMapper;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for pipeline items — a single detail-only path. Fase 6 re-cables this
 * controller onto the {@link QueryPipelineItemUseCase} inbound port; the Mongo repository
 * is no longer injected here.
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

    private final QueryPipelineItemUseCase useCase;

    public PipelineItemsController(QueryPipelineItemUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/{fileName:.+}")
    public PipelineItemResponse detail(@PathVariable String fileName) {
        return useCase.findById(fileName)
                .map(PipelineItemMapper::toResponse)
                .orElseThrow(() -> PipelineNotFoundException.forItem(fileName));
    }
}
