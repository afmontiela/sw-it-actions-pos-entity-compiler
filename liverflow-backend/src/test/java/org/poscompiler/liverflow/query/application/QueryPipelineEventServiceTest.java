package org.poscompiler.liverflow.query.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.out.DlqTopicPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineEventRepositoryPort;

class QueryPipelineEventServiceTest {

    private PipelineEventRepositoryPort eventPort;
    private DlqTopicPublisherPort dlqTopicPublisherPort;
    private DomainEventPublisherPort domainEventPublisherPort;
    private QueryPipelineEventService service;

    @BeforeEach
    void setUp() {
        eventPort = mock(PipelineEventRepositoryPort.class);
        dlqTopicPublisherPort = mock(DlqTopicPublisherPort.class);
        domainEventPublisherPort = mock(DomainEventPublisherPort.class);
        service = new QueryPipelineEventService(eventPort, dlqTopicPublisherPort, domainEventPublisherPort);
    }

    @Test
    void republishDlqEventFiltersDeadLetterAttributesInjectsMetadataRecordsAuditAndBroadcasts() {
        String eventId = "671000000000000000000001";
        PipelineEvent dlqEvent = new PipelineEvent(
                eventId,
                "orchestrator-prices-dlq",
                PipelineStage.DLQ,
                "msg-dlq-10",
                "cid-prices-10",
                null,
                "prices",
                Map.of(
                        "x-correlation-id", "cid-prices-10",
                        "CloudPubSubDeadLetterSourceDeliveryCount", "5",
                        "CloudPubSubDeadLetterSourceSubscription", "serviciosretail.orchestrate-prices.sub.add.v1.dev.monitor1"
                ),
                "{\"correlationId\":\"cid-prices-10\",\"entity\":\"prices\"}",
                Instant.parse("2026-11-03T10:00:00Z"),
                Instant.parse("2026-11-03T10:00:01Z")
        );

        when(eventPort.findById(eventId)).thenReturn(Optional.of(dlqEvent));
        when(dlqTopicPublisherPort.publish(eq("orchestrator-prices-dlq"), any(byte[].class), any()))
                .thenReturn("msg-repub-555");

        PipelineEvent persistedUpdated = new PipelineEvent(
                eventId,
                "orchestrator-prices-dlq",
                PipelineStage.DLQ,
                "msg-dlq-10",
                "cid-prices-10",
                null,
                "prices",
                dlqEvent.attributes(),
                dlqEvent.payloadRaw(),
                dlqEvent.publishTime(),
                dlqEvent.receivedAt(),
                Instant.parse("2026-11-03T12:00:00Z"),
                "msg-repub-555",
                1
        );
        when(eventPort.recordRepublish(eq(eventId), any(Instant.class), eq("msg-repub-555")))
                .thenReturn(Optional.of(persistedUpdated));

        Optional<PipelineEvent> result = service.republishDlqEvent(eventId);

        assertThat(result).isPresent();
        assertThat(result.get().republishedMessageId()).isEqualTo("msg-repub-555");
        assertThat(result.get().republishCount()).isEqualTo(1);

        ArgumentCaptor<byte[]> payloadCaptor = ArgumentCaptor.forClass(byte[].class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> attrsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(dlqTopicPublisherPort).publish(
                eq("orchestrator-prices-dlq"), payloadCaptor.capture(), attrsCaptor.capture());

        assertThat(new String(payloadCaptor.getValue(), StandardCharsets.UTF_8))
                .isEqualTo("{\"correlationId\":\"cid-prices-10\",\"entity\":\"prices\"}");

        Map<String, String> sentAttrs = attrsCaptor.getValue();
        assertThat(sentAttrs)
                .containsEntry("x-correlation-id", "cid-prices-10")
                .containsEntry("x-dlq-republished-from-event-id", eventId)
                .containsKey("x-dlq-republished-at")
                .doesNotContainKey("CloudPubSubDeadLetterSourceDeliveryCount")
                .doesNotContainKey("CloudPubSubDeadLetterSourceSubscription");

        verify(eventPort).recordRepublish(eq(eventId), any(Instant.class), eq("msg-repub-555"));
        verify(domainEventPublisherPort).runUpdated("cid-prices-10");
    }

    @Test
    void republishDlqEventReturnsEmptyWhenEventNotFound() {
        String eventId = "671000000000000000000404";
        when(eventPort.findById(eventId)).thenReturn(Optional.empty());

        Optional<PipelineEvent> result = service.republishDlqEvent(eventId);

        assertThat(result).isEmpty();
        verify(dlqTopicPublisherPort, never()).publish(any(), any(), any());
        verify(eventPort, never()).recordRepublish(any(), any(), any());
        verify(domainEventPublisherPort, never()).runUpdated(any());
    }

    @Test
    void republishDlqEventThrowsIllegalArgumentExceptionWhenStageIsNotDlq() {
        String eventId = "671000000000000000000002";
        PipelineEvent nonDlqEvent = new PipelineEvent(
                eventId,
                "orchestrator-prices",
                PipelineStage.ORCHESTRATOR,
                "msg-orch-1",
                "cid-1",
                null,
                "prices",
                Map.of(),
                "{}",
                Instant.parse("2026-11-03T10:00:00Z"),
                Instant.parse("2026-11-03T10:00:01Z")
        );
        when(eventPort.findById(eventId)).thenReturn(Optional.of(nonDlqEvent));

        assertThatThrownBy(() -> service.republishDlqEvent(eventId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Only DLQ events can be republished");

        verify(dlqTopicPublisherPort, never()).publish(any(), any(), any());
    }
}
