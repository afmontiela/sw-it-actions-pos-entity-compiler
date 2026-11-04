package org.poscompiler.liverflow.query.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.PipelineEvent;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;
import org.poscompiler.liverflow.shared.core.port.in.EventListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineEventUseCase;
import org.poscompiler.liverflow.shared.core.port.out.DlqTopicPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineEventRepositoryPort;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Application service — implements {@link QueryPipelineEventUseCase}.
 */
@Service
public class QueryPipelineEventService implements QueryPipelineEventUseCase {

    private static final String DEAD_LETTER_ATTR_PREFIX = "CloudPubSubDeadLetter";
    private static final String ATTR_REPUBLISHED_FROM = "x-dlq-republished-from-event-id";
    private static final String ATTR_REPUBLISHED_AT = "x-dlq-republished-at";

    private final PipelineEventRepositoryPort eventPort;
    private final DlqTopicPublisherPort dlqTopicPublisherPort;
    private final DomainEventPublisherPort domainEventPublisherPort;

    public QueryPipelineEventService(PipelineEventRepositoryPort eventPort) {
        this(eventPort, null, null);
    }

    @Autowired
    public QueryPipelineEventService(PipelineEventRepositoryPort eventPort,
                                     DlqTopicPublisherPort dlqTopicPublisherPort,
                                     DomainEventPublisherPort domainEventPublisherPort) {
        this.eventPort = eventPort;
        this.dlqTopicPublisherPort = dlqTopicPublisherPort;
        this.domainEventPublisherPort = domainEventPublisherPort;
    }

    @Override
    public Optional<PipelineEvent> findById(String id) {
        return eventPort.findById(id);
    }

    @Override
    public PageOf<PipelineEvent> list(EventListCriteria criteria) {
        return eventPort.findEvents(criteria);
    }

    @Override
    public Optional<PipelineEvent> republishDlqEvent(String id) {
        Optional<PipelineEvent> found = eventPort.findById(id);
        if (found.isEmpty()) {
            return Optional.empty();
        }

        PipelineEvent event = found.get();
        if (event.stage() != PipelineStage.DLQ) {
            throw new IllegalArgumentException(
                    "Only DLQ events can be republished (eventId=" + id + ", stage=" + event.stage() + ")");
        }
        if (dlqTopicPublisherPort == null) {
            throw new IllegalStateException("DlqTopicPublisherPort is not configured");
        }

        Instant now = Instant.now();
        Map<String, String> cleanAttrs = new LinkedHashMap<>();
        if (event.attributes() != null) {
            for (Map.Entry<String, String> entry : event.attributes().entrySet()) {
                String key = entry.getKey();
                if (key != null && !key.startsWith(DEAD_LETTER_ATTR_PREFIX)) {
                    cleanAttrs.put(key, entry.getValue());
                }
            }
        }
        cleanAttrs.put(ATTR_REPUBLISHED_FROM, event.id());
        cleanAttrs.put(ATTR_REPUBLISHED_AT, now.toString());

        byte[] payloadBytes = toPayloadBytes(event.payloadRaw());
        String republishedMessageId = dlqTopicPublisherPort.publish(
                event.listener(), payloadBytes, Map.copyOf(cleanAttrs));

        Optional<PipelineEvent> updated = eventPort.recordRepublish(event.id(), now, republishedMessageId);

        if (domainEventPublisherPort != null
                && event.correlationId() != null
                && !event.correlationId().isBlank()) {
            domainEventPublisherPort.runUpdated(event.correlationId());
        }

        return updated.or(() -> Optional.of(new PipelineEvent(
                event.id(),
                event.listener(),
                event.stage(),
                event.messageId(),
                event.correlationId(),
                event.fileName(),
                event.moduleName(),
                event.attributes(),
                event.payloadRaw(),
                event.publishTime(),
                event.receivedAt(),
                now,
                republishedMessageId,
                (event.republishCount() != null ? event.republishCount() : 0) + 1
        )));
    }

    private static byte[] toPayloadBytes(String payloadRaw) {
        if (payloadRaw == null || payloadRaw.isEmpty()) {
            return new byte[0];
        }
        if (payloadRaw.startsWith("0x") && payloadRaw.length() % 2 == 0) {
            try {
                return HexFormat.of().parseHex(payloadRaw.substring(2));
            } catch (IllegalArgumentException ignored) {
                // Fall back to UTF-8 if it happens to start with literal "0x" text
            }
        }
        return payloadRaw.getBytes(StandardCharsets.UTF_8);
    }
}
