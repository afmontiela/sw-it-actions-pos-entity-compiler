package org.poscompiler.liverflow.shared.core.model;

/**
 * Core (domain) record of the parsed JSON payload of a {@code WORKER_MESSAGING_RESPONSE}
 * event. {@link #acceptedCount} is non-negative; a value of {@code 0} indicates rejection
 * by the downstream API (the item transitions to {@code REJECTED}).
 *
 * <p>JSON parsing (Jackson) lives in the adapter per design D9. The projection consumes
 * this as an {@code Optional} slot of {@link
 * org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionContext}; an empty optional
 * signals "payload was empty / hex-fallback / malformed" and defaults to
 * {@code acceptedCount = 0} (same behaviour as the pre-refactor {@code
 * PipelineRunService.extractAcceptedCount}).
 */
public record ResponseAck(int acceptedCount) {
}
