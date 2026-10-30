package org.poscompiler.liverflow.shared.core.port.out;

import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;

/**
 * Outbound port — the core-facing side of "notify someone that a domain fact happened".
 * Fase 5 of the hexagonal refactor plugs a WebSocket-backed adapter under this port
 * ({@code infra.websocket.PipelineChangeBroadcasterAdapter}); the core calls these
 * methods from {@code application.IngestEventService} and {@code health.ExternalHealthProber}
 * without knowing a WebSocket exists.
 *
 * <p><strong>Fine-grained shape (design D1)</strong>: 4 flat methods matching the current
 * {@code PipelineChangeBroadcaster} signatures byte-exact. This is a deliberate choice
 * over consolidating {@code runCreated}+{@code runUpdated} into a single
 * {@code runChanged(correlationId, isNew)}: the broadcast test suite
 * ({@code IngestEventServiceBroadcastTest}) pins 10 asserts of the form
 * {@code verify(publisher).runCreated(cid)} / {@code verify(publisher).runUpdated(cid)}
 * byte-exact, and preserving those semantics zero-churn is more valuable than removing
 * the 2nd method. See the refactor master plan invariant #2 (test contracts preserved).
 *
 * <p><strong>No snapshot method here</strong>: the snapshot semantics of the
 * {@code external-health} topic ("send current state to a session that just subscribed")
 * are responsibility of {@code infra.websocket.WebSocketSessionRegistry} (introduced in
 * Fase 5), not of this port. A snapshot is a session-scoped read, not a domain event —
 * the core has no concept of a {@code WebSocketSession} and should not acquire one.
 *
 * <p><strong>Best-effort, in-memory, single-instance</strong>: fan-out is responsibility
 * of the adapter. Dead sessions are silently dropped; events are never re-queued. This
 * is invariant #3 of the master plan — do not introduce a broker in this refactor.
 *
 * <p><strong>No-op when WebSocket disabled</strong>: when {@code monitor.ws.enabled=false}
 * the adapter short-circuits every method to a no-op. The core calls these methods
 * unconditionally — the "should I broadcast?" decision lives on the adapter side so the
 * core does not need to know about the flag.
 */
public interface DomainEventPublisherPort {

    /**
     * Fired the first time a {@code pipelineRuns._id} appears (orchestrator-first path).
     * The adapter emits a {@code run.created} frame to the {@code runs} topic.
     *
     * @param correlationId natural ID of the run (never {@code null}; callers that may
     *                      receive {@code null} must guard before calling).
     */
    void runCreated(String correlationId);

    /**
     * Fired after any subsequent upsert/update to an existing {@code pipelineRuns}
     * document. The adapter emits a {@code run.updated} frame to the {@code runs} topic.
     *
     * @param correlationId natural ID of the run.
     */
    void runUpdated(String correlationId);

    /**
     * Fired after any upsert/update to a {@code pipelineItems} document (parse arrived,
     * response arrived, or either overwrote a prior value). The adapter emits an
     * {@code item.updated} frame to the {@code items} topic.
     *
     * @param fileName      natural ID of the item (never {@code null}).
     * @param correlationId run the item belongs to; MAY be {@code null} for items whose
     *                      backing event didn't carry it (defensive — doesn't happen in
     *                      current practice but the port doesn't enforce it).
     */
    void itemUpdated(String fileName, String correlationId);

    /**
     * Fired by {@code ExternalHealthProber} AFTER a probe produced a REAL UP↔DOWN
     * transition — not the UNKNOWN→X bootstrap, not an UP→UP or DOWN→DOWN re-affirmation.
     * The adapter emits an {@code external-health.changed} frame to the
     * {@code external-health} topic.
     *
     * <p>Carries the full {@link ExternalEndpointStatus} record (now in {@code core.model})
     * so the adapter has access to {@code name}, {@code status}, {@code changedAt},
     * {@code lastCheckedAt} without the port needing to flatten them into 4 arguments.
     *
     * @param status post-transition snapshot of the endpoint.
     */
    void externalHealthChanged(ExternalEndpointStatus status);
}
