package org.poscompiler.liverflow.ingestion.inbound.worker.telemetry;

import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.liverflow.shared.pubsub.PubSubMessageHandler;
import org.springframework.stereotype.Component;

/**
 * Listener for the shared worker-parser format telemetry channel
 * ({@code comerciounificado.serviciosretail.monitor.parser.telemetry}).
 * Captures the per-chunk in-memory format validation metrics and error samples
 * published by every worker-parser before database persistence.
 *
 * <p>Thin pubsub-to-use-case adapter: translates the framework
 * {@link PubSubIncomingMessage} to the domain {@link IncomingMessage} and dispatches to
 * {@link IngestEventUseCase} with {@code stage=PipelineStage.PARSER_TELEMETRY}.
 */
@Component("workerParserTelemetryEventHandler")
public class WorkerParserTelemetryEventHandler implements PubSubMessageHandler {

    private static final String LISTENER = "worker-parser-telemetry";
    private static final PipelineStage STAGE = PipelineStage.PARSER_TELEMETRY;

    private final IngestEventUseCase ingestEventUseCase;

    public WorkerParserTelemetryEventHandler(IngestEventUseCase ingestEventUseCase) {
        this.ingestEventUseCase = ingestEventUseCase;
    }

    @Override
    public void handle(PubSubIncomingMessage message) {
        ingestEventUseCase.ingest(toIncomingMessage(message), LISTENER, STAGE);
    }

    private static IncomingMessage toIncomingMessage(PubSubIncomingMessage m) {
        return new IncomingMessage(m.messageId(), m.publishTime(), m.payload(), m.attributes());
    }
}
