package org.poscompiler.liverflow.query.rest;

/**
 * Error envelope returned by {@link GlobalExceptionHandler} for every failure in the
 * {@code /api/pipeline/**} tree. Four fixed keys — frontend never has to inspect the
 * HTTP status to tell what went wrong at a glance:
 *
 * <ul>
 *   <li>{@code error} — short machine-readable code ({@code BAD_REQUEST},
 *       {@code NOT_FOUND}, {@code INTERNAL_ERROR}).</li>
 *   <li>{@code message} — human-readable reason. Never contains stack traces for 500s.</li>
 *   <li>{@code path} — the request path that failed, for cross-reference with logs.</li>
 * </ul>
 */
public record ErrorResponse(String error, String message, String path) {
}
