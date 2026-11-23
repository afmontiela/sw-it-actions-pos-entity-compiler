package org.poscompiler.liverflow.shared.core.model;

/**
 * Logical stage of a single Pub/Sub message as classified by the handler that received it.
 * One-to-one with the listener names declared under {@code monitor.pubsub.listeners.*}
 * in {@code application.yml}, but kept decoupled from the kebab-case names so persisted
 * values stay stable even if a listener gets renamed.
 *
 * <p>This is the <strong>core (domain) copy</strong> of the enum — Fase 1 of the hexagonal
 * refactor. It coexists with {@code persistence.model.PipelineStage} until Fase 3 renames
 * the persisted copy to {@code *Document} and the mapper translates between them. Both
 * enums have identical constants in the identical order; the mapper is a trivial 1:1
 * conversion by name.
 *
 * <p>The order of constants mirrors the end-to-end flow of a single file through the
 * system — upload hits the bucket, the orchestrator fans out one or more chunks to the
 * worker-parser, the parser emits one request per XML it generates, the downstream
 * API answers with one response per request, and failed deliveries after retries are
 * routed to a Dead-Letter Queue ({@link #DLQ}).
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
