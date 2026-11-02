package org.poscompiler.liverflow.probing.core.model;

import java.time.Instant;

/**
 * Immutable snapshot of a single external endpoint's health as the registry sees it.
 *
 * <ul>
 *   <li>{@link #name} — external identifier of the endpoint (same key as in
 *       {@code monitor.external-health.endpoints.*}). Surfaced in logs, WS broadcasts
 *       and the UI chip.</li>
 *   <li>{@link #status} — current reachability.
 *     <ul>
 *       <li>{@link Status#UP} — the last probe received an HTTP response (any status
 *           100-599).</li>
 *       <li>{@link Status#DOWN} — the last probe failed with a network-level exception
 *           ({@code HttpTimeoutException}, {@code ConnectException}, etc.) before any
 *           response was received.</li>
 *       <li>{@link Status#UNKNOWN} — the endpoint has been registered but no probe has
 *           completed yet (bootstrap state) OR the endpoint has a blank URL so no probe
 *           is scheduled.</li>
 *     </ul>
 *   </li>
 *   <li>{@link #lastCheckedAt} — timestamp of the last probe (success or failure).
 *       {@code null} iff {@code status == UNKNOWN}. Updated on EVERY probe, even if the
 *       status didn't change — useful info for the UI tooltip ("Last check: 20s ago").</li>
 *   <li>{@link #changedAt} — timestamp of the last status transition (UP↔DOWN).
 *       {@code null} iff no transition has happened yet (first probe is bootstrap and
 *       does NOT set this). Enables the UI to show "DOWN desde hace 4m".</li>
 * </ul>
 */
public record ExternalEndpointStatus(
        String name,
        Status status,
        Instant lastCheckedAt,
        Instant changedAt
) {

    public enum Status {
        UP,
        DOWN,
        UNKNOWN
    }

    /**
     * Build the bootstrap snapshot for a freshly-registered endpoint.
     * {@code lastCheckedAt} and {@code changedAt} are both {@code null} until the first
     * probe completes.
     */
    public static ExternalEndpointStatus initial(String name) {
        return new ExternalEndpointStatus(name, Status.UNKNOWN, null, null);
    }
}
