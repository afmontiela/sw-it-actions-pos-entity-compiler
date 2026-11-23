package org.poscompiler.liverflow.shared.persistence.model;

/**
 * Normalized logical stage of a pipeline event. One-to-one with the listener names declared
 * under {@code monitor.pubsub.listeners.*} in {@code application.yml}, but spelled in
 * camelCase so that persisted values are stable even if a listener gets renamed. The mapping
 * from listener to stage lives in each handler (fixed per handler) and in
 * {@code PipelineEventWriter}, never derived at runtime from the kebab-case listener name.
 *
 * <p>The order of the constants mirrors the end-to-end flow of a single file through the
 * system — upload hits the bucket, the orchestrator fans out one or more chunks to the
 * worker-parser, the parser emits one request per XML it generates, the downstream API
 * answers with one response per request, and failed deliveries after retries are routed
 * to a Dead-Letter Queue ({@link #DLQ}).
 */
public enum PipelineStage {
    GCS_UPLOAD,
    ORCHESTRATOR_CONTROL,
    ORCHESTRATOR,
    PARSER_TELEMETRY,
    WORKER_PERSISTENCE,
    WORKER_MESSAGING_REQUEST,
    WORKER_MESSAGING_RESPONSE,
    DLQ
}
