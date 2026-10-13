package org.poscompiler.monitor.events.orchestrator;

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
 * <p>Logs the raw Pub/Sub message (messageId, publishTime, attributes, UTF-8 payload)
 * at INFO level. Does NOT parse the payload into a typed model, does NOT trigger any
 * downstream logic, and does NOT correlate the command with the parser's downstream
 * result; those concerns belong to subsequent OpenSpec changes. First pilot of the
 * per-entity pattern {@code orchestrator-<entity>}; the parser's output lands on the
 * entity-agnostic {@code worker-messaging-request} topic (see design D2 of the
 * {@code add-monitor-orchestrator-exrates-listener} change).
 */
@Component("exratesOrchestratorEventHandler")
public class ExratesOrchestratorEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(ExratesOrchestratorEventHandler.class);

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("orchestrator-exrates event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());
    }
}
