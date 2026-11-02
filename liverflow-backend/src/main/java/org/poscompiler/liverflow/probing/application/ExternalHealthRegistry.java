package org.poscompiler.liverflow.probing.application;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.poscompiler.liverflow.probing.core.model.ExternalEndpointStatus;
import org.springframework.stereotype.Component;

/**
 * In-process registry mapping {@code endpointName} → latest {@link ExternalEndpointStatus}.
 * Thread-safe (backed by {@link ConcurrentHashMap}) because probes execute on the
 * scheduler pool while WebSocket subscriptions read snapshots from Tomcat's HTTP thread
 * pool concurrently.
 *
 * <p>{@link #register(String)} is called at startup by {@link ProbeExternalEndpointService}
 * for EVERY endpoint declared in {@link ExternalHealthProperties}, including those with a
 * blank URL. This ensures the WebSocket snapshot ALWAYS includes every configured
 * endpoint (with {@code UNKNOWN} status) rather than hiding it until the first probe.
 *
 * <p>{@link #update(String, ExternalEndpointStatus.Status, Instant)} is called by the
 * prober after each probe. It returns {@code true} iff the probe produced a real
 * transition (UP↔DOWN) — a change that MUST be broadcast. The bootstrap transition
 * (UNKNOWN → UP or UNKNOWN → DOWN) is deliberately NOT a transition for broadcast
 * purposes (design D7).
 */
@Component
public class ExternalHealthRegistry {

    private final ConcurrentHashMap<String, ExternalEndpointStatus> statuses = new ConcurrentHashMap<>();

    /**
     * Register an endpoint by name. Idempotent — calling {@code register("x")} twice is a
     * no-op and does NOT reset an existing status to UNKNOWN.
     */
    public void register(String name) {
        statuses.computeIfAbsent(name, ExternalEndpointStatus::initial);
    }

    /**
     * Update {@code name}'s probed status at {@code now}. The caller must have already
     * {@link #register(String) registered} the endpoint. Returns {@code true} iff this
     * call represents a real transition (UP↔DOWN, both sides non-null). The bootstrap
     * UNKNOWN→X update returns {@code false} because it reflects observation, not a
     * change in the external world.
     *
     * <p>Side-effects:
     * <ul>
     *   <li>Always updates {@code lastCheckedAt}.</li>
     *   <li>Updates {@code changedAt} iff {@code transitioned == true}.</li>
     *   <li>Preserves the existing {@code changedAt} on a same-status probe
     *       (e.g. UP→UP: last transition timestamp is still accurate).</li>
     * </ul>
     *
     * @throws IllegalStateException if {@code name} was never registered. This is a bug
     *     surface — the prober should never call update without a prior register.
     */
    public boolean update(String name, ExternalEndpointStatus.Status probed, Instant now) {
        if (probed == ExternalEndpointStatus.Status.UNKNOWN) {
            // UNKNOWN is only produced by `initial(...)`; a probe never returns UNKNOWN.
            // Guard against misuse so we don't accidentally regress a known status back.
            throw new IllegalArgumentException("probe cannot update status to UNKNOWN; was " + probed);
        }
        ExternalEndpointStatus[] transitionedRef = new ExternalEndpointStatus[2];
        ExternalEndpointStatus updated = statuses.compute(name, (k, current) -> {
            if (current == null) {
                throw new IllegalStateException("endpoint not registered: " + name);
            }
            transitionedRef[0] = current;
            boolean isBootstrap = current.status() == ExternalEndpointStatus.Status.UNKNOWN;
            boolean isTransition = !isBootstrap && current.status() != probed;
            Instant newChangedAt = isTransition ? now : current.changedAt();
            return new ExternalEndpointStatus(name, probed, now, newChangedAt);
        });
        transitionedRef[1] = updated;
        return transitionedRef[0].status() != ExternalEndpointStatus.Status.UNKNOWN
                && transitionedRef[0].status() != updated.status();
    }

    /**
     * Snapshot of ALL registered endpoints, sorted by name for deterministic wire-format
     * ordering (so the UI and tests see a stable ordering between runs). The returned
     * list is a copy — safe to iterate without holding a lock.
     */
    public List<ExternalEndpointStatus> snapshot() {
        return statuses.values().stream()
                .sorted(Comparator.comparing(ExternalEndpointStatus::name))
                .toList();
    }

    /**
     * Lookup an endpoint by name. Returns {@link Optional#empty()} if the endpoint has
     * never been registered.
     */
    public Optional<ExternalEndpointStatus> get(String name) {
        return Optional.ofNullable(statuses.get(name));
    }

    /** Test helper — clears the registry. Not part of the public contract. */
    void clearForTest() {
        statuses.clear();
    }
}
