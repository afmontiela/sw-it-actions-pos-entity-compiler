package org.poscompiler.monitor.events.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
import org.mockito.InOrder;
import org.poscompiler.monitor.persistence.PipelineEventWriter;
import org.poscompiler.monitor.persistence.PipelineRunService;
import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.pubsub.PubSubIncomingMessage;
import org.slf4j.LoggerFactory;

class ExratesOrchestratorEventHandlerTest {

    private final PipelineEventWriter writer = mock(PipelineEventWriter.class);
    private final PipelineRunService runService = mock(PipelineRunService.class);
    private final ExratesOrchestratorEventHandler handler =
            new ExratesOrchestratorEventHandler(writer, runService);
    private Logger handlerLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachAppender() {
        handlerLogger = (Logger) LoggerFactory.getLogger(ExratesOrchestratorEventHandler.class);
        appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        handlerLogger.detachAppender(appender);
    }

    @Test
    void logsInfoLineAndPersists() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-orch-exrates-1",
                Instant.parse("2026-10-12T15:30:00Z"),
                "{\"bucket\":\"exrates-in\",\"object\":\"rates-20261012.dat\"}".getBytes(StandardCharsets.UTF_8),
                Map.of("entity", "exrates", "trigger", "gcs-upload"));
        PipelineEvent persisted = new PipelineEvent();
        when(writer.append(msg, "orchestrator-exrates", PipelineStage.ORCHESTRATOR)).thenReturn(persisted);

        handler.handle(msg);

        assertThat(appender.list).hasSize(1);
        ILoggingEvent event = appender.list.get(0);
        assertThat(event.getLevel()).isEqualTo(Level.INFO);
        String formatted = event.getFormattedMessage();
        assertThat(formatted).startsWith("orchestrator-exrates event:");
        assertThat(formatted).contains("messageId=msg-orch-exrates-1");
        assertThat(formatted).contains("publishTime=2026-10-12T15:30:00Z");
        assertThat(formatted).contains("entity=exrates");
        assertThat(formatted).contains("trigger=gcs-upload");
        assertThat(formatted).contains("payloadUtf8={\"bucket\":\"exrates-in\",\"object\":\"rates-20261012.dat\"}");

        InOrder order = inOrder(writer, runService);
        order.verify(writer).append(msg, "orchestrator-exrates", PipelineStage.ORCHESTRATOR);
        order.verify(runService).apply(persisted);
    }

    @Test
    void logsHexFallbackForNonUtf8Payload() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-orch-exrates-bin",
                Instant.parse("2026-10-12T15:30:00Z"),
                new byte[]{(byte) 0xC3, (byte) 0x28},
                Map.of());
        when(writer.append(any(), eq("orchestrator-exrates"), eq(PipelineStage.ORCHESTRATOR)))
                .thenReturn(new PipelineEvent());

        handler.handle(msg);

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .contains("payloadUtf8=0xc328");
    }
}
