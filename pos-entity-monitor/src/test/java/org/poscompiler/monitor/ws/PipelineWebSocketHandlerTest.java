package org.poscompiler.monitor.ws;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.monitor.health.ExternalEndpointStatus;
import org.poscompiler.monitor.health.ExternalHealthRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * Protocol-level tests for {@link PipelineWebSocketHandler}. Covers subscribe /
 * unsubscribe routing, malformed-payload tolerance (log + drop, don't close), unknown
 * topic error frame, external-health snapshot-on-subscribe, and session cleanup on close.
 */
class PipelineWebSocketHandlerTest {

    private PipelineChangeBroadcaster broadcaster;
    private ExternalHealthRegistry registry;
    private PipelineWebSocketHandler handler;
    private WebSocketSession session;

    @BeforeEach
    void setUp() {
        broadcaster = mock(PipelineChangeBroadcaster.class);
        registry = new ExternalHealthRegistry();
        handler = new PipelineWebSocketHandler(broadcaster, provider(registry));
        session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("sess-1");
    }

    /** Minimal fake {@link ObjectProvider} that returns the given instance from `getIfAvailable`. */
    @SuppressWarnings({"unchecked"})
    private static ObjectProvider<ExternalHealthRegistry> provider(ExternalHealthRegistry reg) {
        ObjectProvider<ExternalHealthRegistry> p = mock(ObjectProvider.class);
        when(p.getIfAvailable()).thenReturn(reg);
        return p;
    }

    @Test
    void subscribeToRunsRegistersWithBroadcaster() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\",\"topic\":\"runs\"}"));
        verify(broadcaster).register(session, PipelineChangeEvent.TOPIC_RUNS);
    }

    @Test
    void subscribeToItemsRegistersWithBroadcaster() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\",\"topic\":\"items\"}"));
        verify(broadcaster).register(session, PipelineChangeEvent.TOPIC_ITEMS);
    }

    @Test
    void unsubscribeRemovesFromTopic() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"unsubscribe\",\"topic\":\"runs\"}"));
        verify(broadcaster).unregister(session, PipelineChangeEvent.TOPIC_RUNS);
    }

    @Test
    void unknownTopicRepliesWithErrorFrameAndDoesNotRegister() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\",\"topic\":\"zebras\"}"));

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(captor.capture());
        String payload = captor.getValue().getPayload();
        assertTrue(payload.contains("\"type\":\"error\""), "Expected error type in: " + payload);
        assertTrue(payload.contains("unknown topic: zebras"), "Expected message in: " + payload);
        verify(broadcaster, never()).register(any(), any());
    }

    @Test
    void malformedJsonIsIgnoredWithoutClosingTheConnection() throws Exception {
        handler.handleMessage(session, new TextMessage("not even json"));
        verify(broadcaster, never()).register(any(), any());
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    void nonObjectJsonIsIgnoredWithoutClosing() throws Exception {
        handler.handleMessage(session, new TextMessage("[1, 2, 3]"));
        verify(broadcaster, never()).register(any(), any());
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    void frameMissingTypeOrTopicIsIgnored() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\"}"));
        handler.handleMessage(session, new TextMessage("{\"topic\":\"runs\"}"));
        verify(broadcaster, never()).register(any(), any());
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    void unknownTypeIsIgnored() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"shout\",\"topic\":\"runs\"}"));
        verify(broadcaster, never()).register(any(), any());
        verify(broadcaster, never()).unregister(any(), any());
        verify(session, never()).close(any(CloseStatus.class));
    }

    @Test
    void unsubscribeFromUnknownTopicIsSilentlyNoOp() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"unsubscribe\",\"topic\":\"zebras\"}"));
        verify(broadcaster, never()).unregister(any(), any());
        // No error frame on unsubscribe from an unknown topic (idempotent).
        verify(session, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void afterConnectionClosedRemovesSessionFromAllTopics() {
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);
        verify(broadcaster).removeSession(session);
    }

    @Test
    void afterConnectionClosedWithErrorStatusAlsoRemovesSession() {
        handler.afterConnectionClosed(session, CloseStatus.SERVER_ERROR);
        verify(broadcaster).removeSession(session);
    }

    @Test
    void subscribeIsIdempotentFromHandlerPerspective() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\",\"topic\":\"runs\"}"));
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\",\"topic\":\"runs\"}"));
        // Both calls reach the broadcaster; dedup is the broadcaster's responsibility (Set).
        verify(broadcaster, org.mockito.Mockito.times(2))
                .register(eq(session), eq(PipelineChangeEvent.TOPIC_RUNS));
    }

    // --- external-health topic -----------------------------------------------------

    @Test
    void subscribeToExternalHealthRegistersAndSendsSnapshot() throws Exception {
        registry.register("estate-manager");
        registry.update("estate-manager", ExternalEndpointStatus.Status.UP, Instant.parse("2026-10-15T10:00:00Z"));

        handler.handleMessage(session,
                new TextMessage("{\"type\":\"subscribe\",\"topic\":\"external-health\"}"));

        verify(broadcaster).register(session, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
        ArgumentCaptor<List<ExternalEndpointStatus>> captor =
                ArgumentCaptor.forClass(List.class);
        verify(broadcaster).sendExternalHealthSnapshot(eq(session), captor.capture());
        List<ExternalEndpointStatus> snapshot = captor.getValue();
        assertSame(1, snapshot.size());
        assertSame(ExternalEndpointStatus.Status.UP, snapshot.get(0).status());
    }

    @Test
    void subscribeToExternalHealthWithEmptyRegistryEmitsEmptySnapshot() throws Exception {
        handler.handleMessage(session,
                new TextMessage("{\"type\":\"subscribe\",\"topic\":\"external-health\"}"));

        verify(broadcaster).register(session, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
        verify(broadcaster).sendExternalHealthSnapshot(eq(session), eq(List.of()));
    }

    @Test
    void subscribeToExternalHealthWithoutRegistryStillEmitsSnapshotWithEmptyList() throws Exception {
        PipelineWebSocketHandler isolated =
                new PipelineWebSocketHandler(broadcaster, provider(null));
        isolated.handleMessage(session,
                new TextMessage("{\"type\":\"subscribe\",\"topic\":\"external-health\"}"));

        verify(broadcaster).sendExternalHealthSnapshot(eq(session), eq(List.of()));
    }

    @Test
    void unsubscribeFromExternalHealthDelegatesToBroadcaster() throws Exception {
        handler.handleMessage(session,
                new TextMessage("{\"type\":\"unsubscribe\",\"topic\":\"external-health\"}"));

        verify(broadcaster).unregister(session, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
    }

    @Test
    void subscribeToRunsDoesNotTriggerSnapshotForExternalHealth() throws Exception {
        handler.handleMessage(session,
                new TextMessage("{\"type\":\"subscribe\",\"topic\":\"runs\"}"));

        verify(broadcaster, never()).sendExternalHealthSnapshot(any(), any());
    }
}
