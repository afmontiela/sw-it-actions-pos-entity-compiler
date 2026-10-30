package org.poscompiler.liverflow.realtime.infra;

import java.io.IOException;
import java.util.Set;

import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.realtime.ws.ExternalHealthChangedEvent;
import org.poscompiler.liverflow.realtime.ws.PipelineChangeEvent;
import org.poscompiler.liverflow.realtime.ws.PipelineWsProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import tools.jackson.databind.json.JsonMapper;

/**
 * WebSocket-backed adapter of {@link DomainEventPublisherPort}. One of the two halves of
 * the former {@code ws.PipelineChangeBroadcaster} (Fase 5 split): this class owns the
 * topic fan-out of domain events; the sibling {@link WebSocketSessionRegistry} owns
 * session lifecycle and session-scoped sends (snapshot).
 *
 * <p>Each publish method:
 * <ol>
 *   <li>Short-circuits to a no-op when {@link PipelineWsProperties#isEnabled()} is
 *       {@code false} or the input identifier is {@code null}.</li>
 *   <li>Constructs the wire frame via the matching record factory
 *       ({@link PipelineChangeEvent#runCreated}, {@link PipelineChangeEvent#runUpdated},
 *       {@link PipelineChangeEvent#itemUpdated}, {@link ExternalHealthChangedEvent#from}).</li>
 *   <li>Delegates to {@link #broadcastToTopic} which serializes, iterates
 *       {@link WebSocketSessionRegistry#sessionsOf} and writes to each session.</li>
 * </ol>
 *
 * <p><strong>Write-then-notify</strong>: the core calls these methods ONLY after the
 * corresponding Mongo write succeeded. If the write failed, no publish happens, and
 * Pub/Sub re-delivery → dedupe at {@code (listener, messageId)} ensures no duplicate.
 *
 * <p><strong>Dead sessions are cleaned up on failure</strong>: an {@link IOException}
 * / {@link IllegalStateException} on {@code sendMessage} removes the session from the
 * registry across every topic. The event is NOT re-queued — the client reconnects,
 * re-subscribes, and sees the latest state via a REST refetch triggered by the next
 * event it DOES receive.
 */
@Component
public class PipelineChangeBroadcasterAdapter implements DomainEventPublisherPort {

    private static final Logger log = LoggerFactory.getLogger(PipelineChangeBroadcasterAdapter.class);

    private final WebSocketSessionRegistry sessionRegistry;
    private final PipelineWsProperties properties;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public PipelineChangeBroadcasterAdapter(WebSocketSessionRegistry sessionRegistry,
                                            PipelineWsProperties properties) {
        this.sessionRegistry = sessionRegistry;
        this.properties = properties;
    }

    @Override
    public void runCreated(String correlationId) {
        if (!properties.isEnabled() || correlationId == null) {
            return;
        }
        PipelineChangeEvent event = PipelineChangeEvent.runCreated(correlationId);
        broadcastToTopic(PipelineChangeEvent.TOPIC_RUNS, event, event.type());
    }

    @Override
    public void runUpdated(String correlationId) {
        if (!properties.isEnabled() || correlationId == null) {
            return;
        }
        PipelineChangeEvent event = PipelineChangeEvent.runUpdated(correlationId);
        broadcastToTopic(PipelineChangeEvent.TOPIC_RUNS, event, event.type());
    }

    @Override
    public void itemUpdated(String fileName, String correlationId) {
        if (!properties.isEnabled() || fileName == null) {
            return;
        }
        PipelineChangeEvent event = PipelineChangeEvent.itemUpdated(fileName, correlationId);
        broadcastToTopic(PipelineChangeEvent.TOPIC_ITEMS, event, event.type());
    }

    @Override
    public void externalHealthChanged(ExternalEndpointStatus status) {
        if (!properties.isEnabled() || status == null) {
            return;
        }
        ExternalHealthChangedEvent event = ExternalHealthChangedEvent.from(status);
        broadcastToTopic(PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH, event, ExternalHealthChangedEvent.TYPE);
    }

    // -- Internals ----------------------------------------------------------------------

    private void broadcastToTopic(String topic, Object event, String eventTypeForLog) {
        Set<WebSocketSession> sessions = sessionRegistry.sessionsOf(topic);
        if (sessions.isEmpty()) {
            return;
        }
        TextMessage message = serialize(event, eventTypeForLog);
        if (message == null) {
            return;
        }
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                sessionRegistry.removeSession(session);
                continue;
            }
            try {
                session.sendMessage(message);
            } catch (IOException | IllegalStateException e) {
                log.warn("Failed to send {} to session {}; removing. error={}",
                        eventTypeForLog, session.getId(), e.toString());
                sessionRegistry.removeSession(session);
            }
        }
    }

    private TextMessage serialize(Object event, String eventTypeForLog) {
        try {
            return new TextMessage(mapper.writeValueAsString(event));
        } catch (RuntimeException e) {
            log.warn("Failed to serialize event type={} ; dropping broadcast. error={}",
                    eventTypeForLog, e.toString());
            return null;
        }
    }
}
