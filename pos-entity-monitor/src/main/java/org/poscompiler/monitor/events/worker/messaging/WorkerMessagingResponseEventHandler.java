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
 * Listener for the response/ACK published by the API that the worker-messaging calls when
 * sending outbound messages. The request side (the XML the worker-parsers publish and the
 * worker-messaging consumes) is observed by {@link WorkerMessagingRequestEventHandler};
 * this handler closes the request→response circuit from the monitor's perspective.
 *
 * <p>After logging, persists the event to {@code pipelineEvents} via
 * {@link PipelineEventWriter} and routes it through {@link PipelineRunService}, which
 * dedup-pushes a response onto the matching {@code pipelineItem} (by {@code messageId})
 * and bumps the {@code counters.responded}/{@code counters.accepted} counters on the
 * owning {@code pipelineRun}. If the matching item does not exist yet (response arrived
 * before the parse), it is created in {@code PARSED_PENDING} state.
 */
@Component("workerMessagingResponseEventHandler")
public class WorkerMessagingResponseEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(WorkerMessagingResponseEventHandler.class);
    private static final String LISTENER = "worker-messaging-response";

    private final PipelineEventWriter eventWriter;
    private final PipelineRunService runService;

    public WorkerMessagingResponseEventHandler(PipelineEventWriter eventWriter, PipelineRunService runService) {
        this.eventWriter = eventWriter;
        this.runService = runService;
    }

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("worker-messaging-response event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());

        PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.WORKER_MESSAGING_RESPONSE);
        runService.apply(event);
    }
}
