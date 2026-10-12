package org.poscompiler.monitor.events.worker.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.slf4j.LoggerFactory;

class WorkerMessagingResponseEventHandlerTest {

    private final WorkerMessagingResponseEventHandler handler = new WorkerMessagingResponseEventHandler();
    private Logger handlerLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachAppender() {
        handlerLogger = (Logger) LoggerFactory.getLogger(WorkerMessagingResponseEventHandler.class);
        appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        handlerLogger.detachAppender(appender);
    }

    @Test
    void logsInfoLineWithAllFields() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-messaging-response-1",
                Instant.parse("2026-10-12T15:30:00Z"),
                "{\"status\":\"OK\",\"correlationId\":\"abc-123\"}".getBytes(StandardCharsets.UTF_8),
                Map.of("status", "OK", "source", "messaging-api"));

        handler.handle(msg);

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        String formatted = event.getFormattedMessage();
        assertThat(formatted).startsWith("worker-messaging-response event:");
        assertThat(formatted).contains("messageId=msg-messaging-response-1");
        assertThat(formatted).contains("publishTime=2026-10-12T15:30:00Z");
        assertThat(formatted).contains("status=OK");
        assertThat(formatted).contains("source=messaging-api");
        assertThat(formatted).contains("payloadUtf8={\"status\":\"OK\",\"correlationId\":\"abc-123\"}");
    }

    @Test
    void logsHexFallbackForNonUtf8Payload() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-messaging-response-bin",
                Instant.parse("2026-10-12T15:30:00Z"),
                new byte[]{(byte) 0xC3, (byte) 0x28},
                Map.of());

        handler.handle(msg);

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .contains("payloadUtf8=0xc328");
    }
}
