package org.poscompiler.liverflow.shared.core.model;

/**
 * Core (domain) record of the parsed JSON payload of a {@code WORKER_MESSAGING_RESPONSE}
 * event. {@link #acceptedCount} is the number of records the downstream API reported.
 *
 * <p>{@code callAccepted} is the business outcome. A 2xx / {@code status=OK} call is
 * accepted even when the body does not include a positive {@code acceptedCount}.
 * An HTTP error or {@code status=ERROR} is rejected even if a nested count is present.
 * Count-only payloads (no status) stay accepted only when {@code acceptedCount > 0}.
 *
 * <p>JSON parsing (Jackson) lives in the adapter per design D9. The projection consumes
 * this as an {@code Optional} slot of {@link
 * org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionContext}; an empty optional
 * signals "payload was empty / hex-fallback / malformed" and defaults to
 * {@code acceptedCount = 0}.
 */
public record ResponseAck(int acceptedCount, boolean callAccepted) {

    /** Count-only payload: accepted exactly when the count is positive. */
    public ResponseAck(int acceptedCount) {
        this(acceptedCount, acceptedCount > 0);
    }
}
