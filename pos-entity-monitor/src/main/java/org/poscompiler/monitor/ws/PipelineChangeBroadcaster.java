package org.poscompiler.monitor.ws;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.poscompiler.monitor.health.ExternalEndpointStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import tools.jackson.databind.json.JsonMapper;

/**
 * In-process fan-out of {@link PipelineChangeEvent}s to currently-connected WebSocket
 * clients, keyed by topic. Thread-safe: both the per-topic session sets and the per-topic
 * registry use concurrent collections, so concurrent handshakes, broadcasts and
 * disconnections do not require external synchronization.
 *
 * <p>When {@link PipelineWsProperties#isEnabled()} is {@code false}, the broadcaster
 * short-circuits every public method to a no-op (except trivially: {@code register} /
 * {@code unregister} / {@code removeSession} still manage the session set so a transition
 * from {@code false} back to {@code true} without a restart would be well-defined — but
 * the config flag is read at startup only, so this is defensive). Broadcast methods
 * return immediately without iterating sessions. See
 * {@code add-monitor-realtime-websocket} design D7.
 *
 * <p>Fan-out is best-effort: a broken session (socket closed, I/O error) is skipped and
 * removed from every topic registry so the next broadcast doesn't retry it. The event is
 * NOT re-queued — the client reconnects, re-subscribes, and will see the latest state via
 * a REST refetch triggered by the next event it DOES receive. See design D2.
 */
@Component
public class PipelineChangeBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(PipelineChangeBroadcaster.class);

    private final PipelineWsProperties properties;
    private final JsonMapper mapper = JsonMapper.builder().build();

    /** topic ({@value PipelineChangeEvent#TOPIC_RUNS} / {@value PipelineChangeEvent#TOPIC_ITEMS}) → sessions. */
    private final ConcurrentHashMap<String, Set<WebSocketSession>> sessionsByTopic =
            new ConcurrentHashMap<>();

    public PipelineChangeBroadcaster(PipelineWsProperties properties) {
        this.properties = properties;
    }

    // -- Session registry ---------------------------------------------------------------

    /**
     * Add {@code session} to the fan-out set for {@code topic}. Idempotent: registering the
     * same session twice is a no-op. When the broadcaster is disabled, the registration is
     * still accepted (so the handshake doesn't fail with a misleading error) but no
     * broadcasts will reach it.
     */
    public void register(WebSocketSession session, String topic) {
        sessionsByTopic
                .computeIfAbsent(topic, k -> ConcurrentHashMap.newKeySet())
                .add(session);
    }

    /**
     * Remove {@code session} from the fan-out set for {@code topic}. Idempotent.
     */
    public void unregister(WebSocketSession session, String topic) {
        Set<WebSocketSession> sessions = sessionsByTopic.get(topic);
        if (sessions != null) {
            sessions.remove(session);
        }
    }

    /**
     * Remove {@code session} from EVERY topic. Called from
     * {@link PipelineWebSocketHandler#afterConnectionClosed} to make the handshake→close
     * lifecycle self-contained from the handler's perspective.
     */
    public void removeSession(WebSocketSession session) {
        sessionsByTopic.values().forEach(set -> set.remove(session));
    }

    /** Count of distinct sessions currently subscribed to {@code topic}. For tests + health. */
    public int sessionCount(String topic) {
        Set<WebSocketSession> sessions = sessionsByTopic.get(topic);
        return sessions == null ? 0 : sessions.size();
    }

    // -- Public broadcast API -----------------------------------------------------------

    /**
     * Emit a {@code run.created} to every session subscribed to the {@code runs} topic.
     * Called from {@link org.poscompiler.monitor.persistence.PipelineRunService} the first
     * time a {@code pipelineRuns._id} appears (orchestrator-first path).
     */
    public void runCreated(String correlationId) {
        if (!properties.isEnabled() || correlationId == null) {
            return;
        }
        broadcast(PipelineChangeEvent.runCreated(correlationId));
    }

    /**
     * Emit a {@code run.updated} to every session subscribed to the {@code runs} topic.
     * Called after any upsert/update to an existing {@code pipelineRuns} document.
     */
    public void runUpdated(String correlationId) {
        if (!properties.isEnabled() || correlationId == null) {
            return;
        }
        broadcast(PipelineChangeEvent.runUpdated(correlationId));
    }

    /**
     * Emit an {@code item.updated} to every session subscribed to the {@code items} topic.
     * Called after any upsert/update to a {@code pipelineItems} document.
     * {@code correlationId} may be {@code null} if the event doesn't carry it (shouldn't
     * happen in practice, but the write path doesn't enforce it).
     */
    public void itemUpdated(String fileName, String correlationId) {
        if (!properties.isEnabled() || fileName == null) {
            return;
        }
        broadcast(PipelineChangeEvent.itemUpdated(fileName, correlationId));
    }

    /**
     * Emit an {@code external-health.changed} to every session subscribed to the
     * {@code external-health} topic. Called by
     * {@link org.poscompiler.monitor.health.ExternalHealthProber} AFTER a probe produced
     * a real UP↔DOWN transition (not bootstrap). See
     * {@code add-monitor-estate-manager-healthcheck} design D7+D8.
     */
    public void externalHealthChanged(ExternalEndpointStatus status) {
        if (!properties.isEnabled() || status == null) {
            return;
        }
        broadcastToTopic(PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH,
                ExternalHealthChangedEvent.from(status),
                ExternalHealthChangedEvent.TYPE);
    }

    /**
     * Send a one-shot {@code external-health.snapshot} to a SINGLE session. Used by
     * {@link PipelineWebSocketHandler} the moment a client subscribes to the
     * {@code external-health} topic — the snapshot carries the current state of every
     * registered endpoint so the client can paint the initial state without a parallel
     * REST round-trip. See design D2.
     *
     * <p>No-op when the broadcaster is disabled or the session is closed.
     */
    public void sendExternalHealthSnapshot(WebSocketSession session,
                                           List<ExternalEndpointStatus> endpoints) {
        if (!properties.isEnabled() || session == null || !session.isOpen() || endpoints == null) {
            return;
        }
        ExternalHealthSnapshotEvent event = ExternalHealthSnapshotEvent.of(endpoints);
        TextMessage message = serialize(event, ExternalHealthSnapshotEvent.TYPE);
        if (message == null) {
            return;
        }
        try {
            session.sendMessage(message);
        } catch (IOException | IllegalStateException e) {
            log.warn("Failed to send external-health.snapshot to session {}; removing. error={}",
                    session.getId(), e.toString());
            removeSession(session);
        }
    }

    // -- Internals ----------------------------------------------------------------------

    private void broadcast(PipelineChangeEvent event) {
        broadcastToTopic(event.topic(), event, event.type());
    }

    private void broadcastToTopic(String topic, Object event, String eventTypeForLog) {
        Set<WebSocketSession> sessions = sessionsByTopic.get(topic);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        TextMessage message = serialize(event, eventTypeForLog);
        if (message == null) {
            return;
        }
        for (WebSocketSession session : sessions) {
            if (!session.isOpen()) {
                removeSession(session);
                continue;
            }
            try {
                session.sendMessage(message);
            } catch (IOException | IllegalStateException e) {
                log.warn("Failed to send {} to session {}; removing. error={}",
                        eventTypeForLog, session.getId(), e.toString());
                removeSession(session);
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
