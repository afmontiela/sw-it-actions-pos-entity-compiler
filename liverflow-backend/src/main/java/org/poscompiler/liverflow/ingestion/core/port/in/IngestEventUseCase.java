package org.poscompiler.liverflow.ingestion.core.port.in;

import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;

/**
 * Inbound port — the single entry point for ingesting a Pub/Sub message into the pipeline
 * projection. Fase 4 of the hexagonal refactor plugs the thin handler layer on top of this
 * port: each of the four {@code events/<source>/*EventHandler} beans becomes a one-liner
 * that calls {@link #ingest} with the stage it knows about (as a hardcoded constant —
 * findings §1 of Fase 0 confirmed this needs no {@code StageClassifier}).
 *
 * <p><strong>ACK / NACK contract</strong>: this method follows the pubsub framework
 * contract exactly — a normal return triggers ACK on the enclosing {@code
 * BasicAcknowledgeablePubsubMessage}; a thrown {@link RuntimeException} triggers NACK.
 * Retry policy stays server-side on the Pub/Sub subscription (invariant #2 of the master
 * plan). The {@code core} does not implement retry.
 *
 * <p>Idempotency against Pub/Sub re-delivery is honoured by the chain of adapters
 * downstream: {@code PipelineEventRepositoryPort.append} dedupes by {@code (listener,
 * messageId)}, and the write-then-notify pattern ensures that re-deliveries that find no
 * state change neither increment counters nor broadcast a frame (preserves invariant #7).
 */
public interface IngestEventUseCase {

    /**
     * Ingest one message, classifying it as the given {@link PipelineStage}. Must be
     * invoked by exactly one handler bean per stage; the stage comes from the handler's
     * hardcoded constant, not from any inspection of {@code message} content (findings §1
     * ruled out a {@code StageClassifier}).
     *
     * @param message  the raw incoming payload + metadata.
     * @param listener the kebab-case listener name as declared under
     *                 {@code monitor.pubsub.listeners.*} in {@code application.yml}
     *                 (e.g. {@code "gcs-upload"}, {@code "worker-messaging-request"}) —
     *                 used by the adapter for the idempotency key.
     * @param stage    logical stage classification.
     */
    void ingest(IncomingMessage message, String listener, PipelineStage stage);
}
