package org.poscompiler.monitor.events.worker.messaging;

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
 * Listener for the request side of the worker-messaging channel: the topic every
 * worker-parser publishes its generated XML to (one message per XML, carrying
 * {@code x-correlation-id}, {@code x-file-name} and {@code x-module-name}) and that the
 * messaging-worker consumes to send it outbound. The topic is shared by all entities, so
 * this handler is entity-agnostic. Its pair on the response side is
 * {@link WorkerMessagingResponseEventHandler}.
 *
 * <p>After logging, persists the event to {@code pipelineEvents} via
 * {@link PipelineEventWriter} and routes it through {@link PipelineRunService}, which
 * creates/updates the matching {@code pipelineItem} (indexed by {@code x-file-name}) and
 * bumps the {@code counters.parsed} counter on the owning {@code pipelineRun}.
 */
@Component("workerMessagingRequestEventHandler")
public class WorkerMessagingRequestEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(WorkerMessagingRequestEventHandler.class);
    private static final String LISTENER = "worker-messaging-request";

    private final PipelineEventWriter eventWriter;
    private final PipelineRunService runService;

    public WorkerMessagingRequestEventHandler(PipelineEventWriter eventWriter, PipelineRunService runService) {
        this.eventWriter = eventWriter;
        this.runService = runService;
    }

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("worker-messaging-request event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());

        PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.WORKER_MESSAGING_REQUEST);
        runService.apply(event);
    }
}
