package org.poscompiler.liverflow.realtime.ws;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;
import org.poscompiler.liverflow.probing.application.ExternalHealthRegistry;
import org.poscompiler.liverflow.realtime.infra.WebSocketSessionRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

/**
 * Protocol-level tests for {@link PipelineWebSocketHandler}. Covers subscribe /
 * unsubscribe routing, malformed-payload tolerance (log + drop, don't close), unknown
 * topic error frame, external-health snapshot-on-subscribe, and session cleanup on close.
 *
 * <p>Fase 5: the handler now depends on {@link WebSocketSessionRegistry} instead of the
 * eliminated {@code PipelineChangeBroadcaster}. The snapshot-on-subscribe path now flows
 * through {@link WebSocketSessionRegistry#sendTargetedSnapshot} with a pre-built
 * {@link ExternalHealthSnapshotEvent} as the payload (handler responsible for the
 * registry→event mapping).
 */
class PipelineWebSocketHandlerTest {

    private WebSocketSessionRegistry sessionRegistry;
    private ExternalHealthRegistry registry;
    private PipelineWebSocketHandler handler;
    private WebSocketSession session;

    @BeforeEach
    void setUp() {
        sessionRegistry = mock(WebSocketSessionRegistry.class);
        registry = new ExternalHealthRegistry();
        handler = new PipelineWebSocketHandler(sessionRegistry, provider(registry));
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
    void subscribeToRunsRegistersWithSessionRegistry() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\",\"topic\":\"runs\"}"));
        verify(sessionRegistry).register(session, PipelineChangeEvent.TOPIC_RUNS);
    }

    @Test
    void subscribeToItemsRegistersWithSessionRegistry() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\",\"topic\":\"items\"}"));
        verify(sessionRegistry).register(session, PipelineChangeEvent.TOPIC_ITEMS);
    }

    @Test
    void unsubscribeFromRunsDelegatesToRegistry() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"unsubscribe\",\"topic\":\"runs\"}"));
        verify(sessionRegistry).unregister(session, PipelineChangeEvent.TOPIC_RUNS);
    }

    @Test
    void subscribeToUnknownTopicEmitsErrorFrameAndDoesNotRegister() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\",\"topic\":\"nope\"}"));

        ArgumentCaptor<TextMessage> cap = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(cap.capture());
        assertTrue(cap.getValue().getPayload().contains("unknown topic"));
        verify(sessionRegistry, never()).register(any(), any());
    }

    @Test
    void malformedJsonIsDroppedSilently() throws Exception {
        handler.handleMessage(session, new TextMessage("not json"));
        verify(sessionRegistry, never()).register(any(), any());
    }

    @Test
    void nonObjectJsonIsDroppedSilently() throws Exception {
        handler.handleMessage(session, new TextMessage("[1,2,3]"));
        verify(sessionRegistry, never()).register(any(), any());
    }

    @Test
    void frameMissingTypeIsDroppedSilently() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"topic\":\"runs\"}"));
        verify(sessionRegistry, never()).register(any(), any());
    }

    @Test
    void frameMissingTopicIsDroppedSilently() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"subscribe\"}"));
        verify(sessionRegistry, never()).register(any(), any());
    }

    @Test
    void unknownTypeIsDroppedSilently() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"foo\",\"topic\":\"runs\"}"));
        verify(sessionRegistry, never()).register(any(), any());
        verify(sessionRegistry, never()).unregister(any(), any());
    }

    @Test
    void unsubscribeFromUnknownTopicIsNoOp() throws Exception {
        handler.handleMessage(session, new TextMessage("{\"type\":\"unsubscribe\",\"topic\":\"nope\"}"));
        verify(sessionRegistry, never()).unregister(any(), any());
    }

    @Test
    void afterConnectionClosedRemovesSessionFromRegistry() {
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);
        verify(sessionRegistry).removeSession(session);
    }

    @Test
    void afterConnectionClosedWithAbnormalStatusStillRemovesSession() {
        handler.afterConnectionClosed(session, CloseStatus.PROTOCOL_ERROR);
        verify(sessionRegistry).removeSession(session);
    }

    @Test
    void duplicateSubscribeReachesRegistryTwice() throws Exception {
        TextMessage sub = new TextMessage("{\"type\":\"subscribe\",\"topic\":\"runs\"}");
        handler.handleMessage(session, sub);
        handler.handleMessage(session, sub);

        // Both calls reach the registry; dedup is the registry's responsibility (Set).
        verify(sessionRegistry, org.mockito.Mockito.times(2))
                .register(eq(session), eq(PipelineChangeEvent.TOPIC_RUNS));
    }

    // --- external-health topic -----------------------------------------------------

    @Test
    void subscribeToExternalHealthRegistersAndSendsSnapshot() throws Exception {
        registry.register("estate-manager");
        registry.update("estate-manager", ExternalEndpointStatus.Status.UP, Instant.parse("2026-10-15T10:00:00Z"));

        handler.handleMessage(session,
                new TextMessage("{\"type\":\"subscribe\",\"topic\":\"external-health\"}"));

        verify(sessionRegistry).register(session, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
        ArgumentCaptor<ExternalHealthSnapshotEvent> captor =
                ArgumentCaptor.forClass(ExternalHealthSnapshotEvent.class);
        verify(sessionRegistry).sendTargetedSnapshot(
                eq(session), captor.capture(), eq(ExternalHealthSnapshotEvent.TYPE));
        ExternalHealthSnapshotEvent snapshot = captor.getValue();
        assertEquals(1, snapshot.endpoints().size());
        assertEquals("UP", snapshot.endpoints().get(0).status());
        assertEquals("estate-manager", snapshot.endpoints().get(0).name());
    }

    @Test
    void subscribeToExternalHealthWithEmptyRegistryEmitsEmptySnapshot() throws Exception {
        handler.handleMessage(session,
                new TextMessage("{\"type\":\"subscribe\",\"topic\":\"external-health\"}"));

        verify(sessionRegistry).register(session, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
        ArgumentCaptor<ExternalHealthSnapshotEvent> captor =
                ArgumentCaptor.forClass(ExternalHealthSnapshotEvent.class);
        verify(sessionRegistry).sendTargetedSnapshot(
                eq(session), captor.capture(), eq(ExternalHealthSnapshotEvent.TYPE));
        assertEquals(0, captor.getValue().endpoints().size());
    }

    @Test
    void subscribeToExternalHealthWithoutRegistryStillEmitsSnapshotWithEmptyList() throws Exception {
        PipelineWebSocketHandler isolated =
                new PipelineWebSocketHandler(sessionRegistry, provider(null));
        isolated.handleMessage(session,
                new TextMessage("{\"type\":\"subscribe\",\"topic\":\"external-health\"}"));

        ArgumentCaptor<ExternalHealthSnapshotEvent> captor =
                ArgumentCaptor.forClass(ExternalHealthSnapshotEvent.class);
        verify(sessionRegistry).sendTargetedSnapshot(
                eq(session), captor.capture(), eq(ExternalHealthSnapshotEvent.TYPE));
        assertSame(0, captor.getValue().endpoints().size());
    }

    @Test
    void unsubscribeFromExternalHealthDelegatesToRegistry() throws Exception {
        handler.handleMessage(session,
                new TextMessage("{\"type\":\"unsubscribe\",\"topic\":\"external-health\"}"));

        verify(sessionRegistry).unregister(session, PipelineChangeEvent.TOPIC_EXTERNAL_HEALTH);
    }

    @Test
    void subscribeToRunsDoesNotTriggerSnapshotForExternalHealth() throws Exception {
        handler.handleMessage(session,
                new TextMessage("{\"type\":\"subscribe\",\"topic\":\"runs\"}"));

        verify(sessionRegistry, never()).sendTargetedSnapshot(any(), any(), any());
    }
}
