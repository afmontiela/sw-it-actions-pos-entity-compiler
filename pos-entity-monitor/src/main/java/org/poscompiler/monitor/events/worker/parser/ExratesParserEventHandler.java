package org.poscompiler.monitor.events.worker.parser;

import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.poscompiler.monitor.pubsub.PubSubMessageHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Phase 2 listener for the worker-parser notifications of the {@code exrates} entity.
 * Logs the raw Pub/Sub message (messageId, publishTime, attributes, UTF-8 payload) at
 * INFO level. Does NOT parse the payload into a typed model, correlate with other
 * entities, persist, or expose anything via REST; those concerns belong to subsequent
 * OpenSpec changes. First pilot of the worker-parser-per-entity pattern (see design D1
 * and D6 of the add-monitor-worker-listeners change).
 */
@Component("exratesParserEventHandler")
public class ExratesParserEventHandler implements PubSubMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(ExratesParserEventHandler.class);

    @Override
    public void handle(PubSubIncomingMessage message) {
        log.info("worker-parser-exrates event: messageId={} publishTime={} attributes={} payloadUtf8={}",
                message.messageId(),
                message.publishTime(),
                message.attributes(),
                message.payloadAsUtf8());
    }
}
