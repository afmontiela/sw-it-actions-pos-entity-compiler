package org.poscompiler.liverflow.query.rest;

/**
 * Thrown by controllers under {@code /api/pipeline/**} when a path-targeted document
 * (run, item, or event) doesn't exist. Caught by {@link GlobalExceptionHandler} and
 * translated into {@code HTTP 404} with the shape {@code {error, message, path}}.
 *
 * <p>The static factories ({@link #forRun}, {@link #forItem}, {@link #forEvent}) are the
 * only intended constructor use so the error message is uniform across controllers and
 * easy to grep for in logs.
 */
public class PipelineNotFoundException extends RuntimeException {

    private PipelineNotFoundException(String message) {
        super(message);
    }

    public static PipelineNotFoundException forRun(String correlationId) {
        return new PipelineNotFoundException("PipelineRun not found: correlationId=" + correlationId);
    }

    public static PipelineNotFoundException forItem(String fileName) {
        return new PipelineNotFoundException("PipelineItem not found: fileName=" + fileName);
    }

    public static PipelineNotFoundException forEvent(String eventId) {
        return new PipelineNotFoundException("PipelineEvent not found: eventId=" + eventId);
    }
}
