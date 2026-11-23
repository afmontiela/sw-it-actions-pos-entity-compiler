package org.poscompiler.liverflow.ingestion.inbound.orchestrator;

import org.poscompiler.liverflow.ingestion.core.port.in.IngestEventUseCase;
import org.poscompiler.liverflow.shared.core.model.IncomingMessage;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.pubsub.PubSubIncomingMessage;
import org.poscompiler.liverflow.shared.pubsub.PubSubMessageHandler;
import org.springframework.stereotype.Component;

/**
 * Listener for the shared orchestrator control channel
 * ({@code comerciounificado.serviciosretail.monitor.orchestrator.control}).
 * Captures the control and source summary event published once per run by the orchestrator
 * after evaluating the SAP header control figure or BigQuery view record count.
 *
 * <p>Thin pubsub-to-use-case adapter: translates the framework
 * {@link PubSubIncomingMessage} to the domain {@link IncomingMessage} and dispatches to
 * {@link IngestEventUseCase} with {@code stage=PipelineStage.ORCHESTRATOR_CONTROL}.
 */
@Component("orchestratorControlEventHandler")
public class OrchestratorControlEventHandler implements PubSubMessageHandler {

    private static final String LISTENER = "orchestrator-control";
    private static final PipelineStage STAGE = PipelineStage.ORCHESTRATOR_CONTROL;

    private final IngestEventUseCase ingestEventUseCase;

    public OrchestratorControlEventHandler(IngestEventUseCase ingestEventUseCase) {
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
