package org.poscompiler.liverflow.realtime.infra;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.poscompiler.liverflow.realtime.ws.PipelineWsProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import tools.jackson.databind.json.JsonMapper;

/**
 * In-process registry of currently-connected WebSocket sessions keyed by topic. One of
 * the two halves of the former {@code ws.PipelineChangeBroadcaster} (Fase 5 split): this
 * class owns session lifecycle (register / unregister / removeSession) and the
 * session-scoped operation {@link #sendTargetedSnapshot}; the sibling
 * {@link PipelineChangeBroadcasterAdapter} owns the topic fan-out of domain events.
 *
 * <p>Thread-safe: per-topic session sets use {@link ConcurrentHashMap} + a concurrent
 * key-set, so concurrent handshakes, broadcasts and disconnections don't require external
 * synchronization.
 *
 * <p>Both the registry and the adapter honor {@link PipelineWsProperties#isEnabled()}:
 * when the flag is {@code false}, {@link #sendTargetedSnapshot} short-circuits to a
 * no-op. Registration still accepts sessions (so the handshake never fails with a
 * misleading error) but no broadcasts will ever reach them. See
 * {@code add-monitor-realtime-websocket} design D7.
 *
 * <p>Fan-out is best-effort: a session with an I/O failure during a snapshot write is
 * silently removed from every topic. The caller receives no exception — the client will
 * reconnect, re-subscribe, and get a fresh snapshot. See design D2.
 */
@Component
public class WebSocketSessionRegistry {

    private static final Logger log = LoggerFactory.getLogger(WebSocketSessionRegistry.class);

    private final PipelineWsProperties properties;
    private final JsonMapper mapper = JsonMapper.builder().build();

    /** topic → sessions subscribed to that topic. */
    private final ConcurrentHashMap<String, Set<WebSocketSession>> sessionsByTopic =
            new ConcurrentHashMap<>();

    public WebSocketSessionRegistry(PipelineWsProperties properties) {
        this.properties = properties;
    }

    // -- Session registry ---------------------------------------------------------------

    /**
     * Add {@code session} to the fan-out set for {@code topic}. Idempotent: registering
     * the same session twice is a no-op. When the broadcaster is disabled the
     * registration is still accepted (so the handshake doesn't fail with a misleading
     * error) but no broadcasts will reach it.
     */
    public void register(WebSocketSession session, String topic) {
        sessionsByTopic
                .computeIfAbsent(topic, k -> ConcurrentHashMap.newKeySet())
                .add(session);
    }

    /** Remove {@code session} from the fan-out set for {@code topic}. Idempotent. */
    public void unregister(WebSocketSession session, String topic) {
        Set<WebSocketSession> sessions = sessionsByTopic.get(topic);
        if (sessions != null) {
            sessions.remove(session);
        }
    }

    /**
     * Remove {@code session} from EVERY topic. Called from the WebSocket handler on
     * {@code afterConnectionClosed} and from the adapter when a broadcast write fails
     * with an {@link IOException} / {@link IllegalStateException}.
     */
    public void removeSession(WebSocketSession session) {
        sessionsByTopic.values().forEach(set -> set.remove(session));
    }

    /** Count of distinct sessions currently subscribed to {@code topic}. For tests + health. */
    public int sessionCount(String topic) {
        Set<WebSocketSession> sessions = sessionsByTopic.get(topic);
        return sessions == null ? 0 : sessions.size();
    }

    /**
     * Immutable view of the sessions currently subscribed to {@code topic}, used by
     * {@link PipelineChangeBroadcasterAdapter} to iterate without being able to mutate
     * the registry (keeps the ownership invariant: only the registry removes sessions
     * from its own structures). Returns an empty set if no sessions subscribed yet.
     */
    public Set<WebSocketSession> sessionsOf(String topic) {
        Set<WebSocketSession> sessions = sessionsByTopic.get(topic);
        return sessions == null ? Set.of() : Collections.unmodifiableSet(sessions);
    }

    // -- Targeted session-scoped send ---------------------------------------------------

    /**
     * Send a one-shot JSON frame to a SINGLE session. Used by the WebSocket handler to
     * push the initial snapshot (today: {@code external-health.snapshot}) immediately
     * after a client subscribes, without going through the per-topic fan-out.
     *
     * <p>No-op when the broadcaster is disabled, the session is {@code null} or closed,
     * or the payload is {@code null}. If serialization or the write fails, the session
     * is removed from every topic (same policy as a dead broadcast target).
     *
     * @param session    target session (never shared — this is session-scoped).
     * @param payload    object to serialize to JSON via Jackson.
     * @param typeForLog event type string used in the WARN log if the send fails (kept
     *                   out of the payload — the caller already encoded it there).
     */
    public void sendTargetedSnapshot(WebSocketSession session, Object payload, String typeForLog) {
        if (!properties.isEnabled() || session == null || !session.isOpen() || payload == null) {
            return;
        }
        TextMessage message = serialize(payload, typeForLog);
        if (message == null) {
            return;
        }
        try {
            session.sendMessage(message);
        } catch (IOException | IllegalStateException e) {
            log.warn("Failed to send {} to session {}; removing. error={}",
                    typeForLog, session.getId(), e.toString());
            removeSession(session);
        }
    }

    private TextMessage serialize(Object event, String typeForLog) {
        try {
            return new TextMessage(mapper.writeValueAsString(event));
        } catch (RuntimeException e) {
            log.warn("Failed to serialize event type={} ; dropping send. error={}",
                    typeForLog, e.toString());
            return null;
        }
    }
}
