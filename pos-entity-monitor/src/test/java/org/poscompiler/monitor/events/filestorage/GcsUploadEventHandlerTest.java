package org.poscompiler.monitor.events.filestorage;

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

class GcsUploadEventHandlerTest {

    private final GcsUploadEventHandler handler = new GcsUploadEventHandler();
    private Logger handlerLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachAppender() {
        handlerLogger = (Logger) LoggerFactory.getLogger(GcsUploadEventHandler.class);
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
                "msg-123",
                Instant.parse("2026-10-06T15:30:00Z"),
                "payload-body".getBytes(StandardCharsets.UTF_8),
                Map.of("eventType", "OBJECT_FINALIZE", "bucketId", "my-bucket"));

        handler.handle(msg);

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        String formatted = event.getFormattedMessage();
        assertThat(formatted).contains("messageId=msg-123");
        assertThat(formatted).contains("publishTime=2026-10-06T15:30:00Z");
        assertThat(formatted).contains("eventType=OBJECT_FINALIZE");
        assertThat(formatted).contains("bucketId=my-bucket");
        assertThat(formatted).contains("payloadUtf8=payload-body");
    }

    @Test
    void logsHexFallbackForNonUtf8Payload() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-bin",
                Instant.parse("2026-10-06T15:30:00Z"),
                new byte[]{(byte) 0xC3, (byte) 0x28},
                Map.of());

        handler.handle(msg);

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .contains("payloadUtf8=0xc328");
    }
}
