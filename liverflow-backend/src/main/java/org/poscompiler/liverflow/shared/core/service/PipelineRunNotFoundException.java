package org.poscompiler.liverflow.shared.core.service;

/**
 * Thrown by {@code application.QueryPipelineRunService.listItemsOfRun(String, ItemListCriteria)}
 * when the parent run (identified by {@code correlationId}) does not exist.
 *
 * <p><strong>Why a dedicated core exception</strong> (Fase 6 design D6): "list items of a
 * run that does not exist" is a precondition violation of the use case, not an HTTP-layer
 * concern — the service enforces the invariant by catching
 * {@code runPort.findById(cid).isEmpty()} and raising this exception BEFORE touching the
 * item port. Centralising the check in the service avoids duplicating "run exists?" in
 * every caller (today only the REST controller; tomorrow potentially CLI, gRPC, etc.).
 *
 * <p>The REST layer catches this exception in {@code PipelineRunsController.getRunItems}
 * (or in {@code GlobalExceptionHandler}, depending on the final wiring choice) and
 * translates it to {@code 404 Not Found} with the same body shape as
 * {@code PipelineNotFoundException.forRun(cid)} — so the HTTP contract observed by
 * {@code PipelineRunsControllerTest} is byte-exact preserved across the refactor.
 *
 * <p>Note the distinction from the related
 * {@code org.poscompiler.liverflow.query.rest.PipelineNotFoundException}:
 * <ul>
 *   <li>This core exception has no awareness of HTTP, Spring, or any transport. It carries
 *       the plain domain identity ({@code correlationId}) and nothing else.</li>
 *   <li>The REST exception is a transport-layer wrapper with factory methods
 *       ({@code forRun}, {@code forItem}, {@code forEvent}) that
 *       {@link org.poscompiler.liverflow.query.rest.GlobalExceptionHandler} already handles.</li>
 * </ul>
 */
public class PipelineRunNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String correlationId;

    public PipelineRunNotFoundException(String correlationId) {
        super("Pipeline run not found: " + correlationId);
        this.correlationId = correlationId;
    }

    /**
     * The {@code correlationId} that could not be resolved. Non-null (consistent with the
     * message, which always includes the value — even if it was {@code null} at the call
     * site, the exception preserves it for diagnostics).
     */
    public String correlationId() {
        return correlationId;
    }
}
