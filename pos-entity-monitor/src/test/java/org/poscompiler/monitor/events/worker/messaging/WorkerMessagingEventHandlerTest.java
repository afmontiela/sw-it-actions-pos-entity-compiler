package org.poscompiler.monitor.events.worker.messaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Stream;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;
import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.slf4j.LoggerFactory;

class WorkerMessagingEventHandlerTest {

    private final WorkerMessagingEventHandler handler = new WorkerMessagingEventHandler();
    private Logger handlerLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachAppender() {
        handlerLogger = (Logger) LoggerFactory.getLogger(WorkerMessagingEventHandler.class);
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
                "msg-messaging-1",
                Instant.parse("2026-10-12T15:30:00Z"),
                "{\"to\":\"customer@example.com\",\"template\":\"welcome\"}".getBytes(StandardCharsets.UTF_8),
                Map.of("channel", "email"));

        handler.handle(msg);

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        String formatted = event.getFormattedMessage();
        assertThat(formatted).startsWith("worker-messaging event:");
        assertThat(formatted).contains("messageId=msg-messaging-1");
        assertThat(formatted).contains("publishTime=2026-10-12T15:30:00Z");
        assertThat(formatted).contains("channel=email");
        assertThat(formatted).contains("payloadUtf8={\"to\":\"customer@example.com\",\"template\":\"welcome\"}");
    }

    /**
     * Documents that this handler is intentionally agnostic to the {@code eventType}
     * attribute carried by the worker-messaging topic. Whether the upstream worker
     * tags a notification as sent, failed, or retried, the handler simply logs it;
     * discrimination (if ever needed) lives downstream in future phases.
     */
    @ParameterizedTest
    @MethodSource("eventTypes")
    void logsRegardlessOfEventTypeAttribute(String eventType) {
        appender.list.clear();
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-messaging-" + eventType,
                Instant.parse("2026-10-12T15:30:00Z"),
                ("{\"eventType\":\"" + eventType + "\"}").getBytes(StandardCharsets.UTF_8),
                Map.of("eventType", eventType));

        handler.handle(msg);

        assertThat(appender.list).hasSize(1);
        String formatted = appender.list.get(0).getFormattedMessage();
        assertThat(formatted).startsWith("worker-messaging event:");
        assertThat(formatted).contains("eventType=" + eventType);
    }

    static Stream<String> eventTypes() {
        return Stream.of("sent", "failed", "retried");
    }
}
