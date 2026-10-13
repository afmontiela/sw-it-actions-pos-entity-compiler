package org.poscompiler.monitor.events.orchestrator;

import org.poscompiler.monitor.persistence.PipelineEventWriter;
import org.poscompiler.monitor.persistence.PipelineRunService;
import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.poscompiler.monitor.pubsub.PubSubMessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Listener for the orchestator command channel of the {@code exrates} entity.
 * Captures the command the orchestator publishes on its per-entity topic to trigger
 * the worker-parser for {@code exrates} — the missing link between the GCS upload
 * notification and the start of the parser.
 *
 * <p>After logging, persists the event to {@code pipelineEvents} via
 * {@link PipelineEventWriter} and routes it through {@link PipelineRunService}, which
 * creates or updates the {@code pipelineRun} for the {@code x-correlation-id} brought
 * by this event. First pilot of the per-entity pattern {@code orchestrator-<entity>};
 * the parser's output lands on the entity-agnostic {@code worker-messaging-request} topic
 * (see design D2 of the {@code add-monitor-orchestrator-exrates-listener} change).
 */
@Component("exratesOrchestratorEventHandler")
public class ExratesOrchestratorEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(ExratesOrchestratorEventHandler.class);
    private static final String LISTENER = "orchestrator-exrates";

    private final PipelineEventWriter eventWriter;
    private final PipelineRunService runService;

    public ExratesOrchestratorEventHandler(PipelineEventWriter eventWriter, PipelineRunService runService) {
        this.eventWriter = eventWriter;
        this.runService = runService;
    }

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("orchestrator-exrates event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());

        PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.ORCHESTRATOR);
        runService.apply(event);
    }
}
