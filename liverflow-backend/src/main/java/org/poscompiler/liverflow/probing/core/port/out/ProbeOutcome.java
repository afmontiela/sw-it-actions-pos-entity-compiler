package org.poscompiler.liverflow.probing.core.port.out;

/**
 * Immutable classification of a single probe performed by an
 * {@link ExternalEndpointProberPort} implementation.
 *
 * <p>Only two outcomes exist at this layer:
 *
 * <ul>
 *   <li>{@link Status#UP} — the adapter received an HTTP response (any status 100-599).
 *       {@link #errorMessage()} is always {@code null} in this case.</li>
 *   <li>{@link Status#DOWN} — the adapter failed with a network-level exception
 *       ({@code HttpTimeoutException}, {@code IOException}, {@code InterruptedException})
 *       or an {@code IllegalArgumentException} from URL parsing before any response was
 *       received. {@link #errorMessage()} carries a human-readable description that the
 *       orchestrator ({@code ProbeExternalEndpointService}) uses as the key for the D10
 *       WARN rate-limit (compare against the previous message to decide WARN vs DEBUG).</li>
 * </ul>
 *
 * <p>Notice that this is strictly {@code UP|DOWN} — there is no {@code UNKNOWN} at this
 * level. {@code UNKNOWN} is a <em>registry</em> state meaning "no probe has completed
 * yet" (bootstrap) or "no URL configured for this endpoint"; it is not an outcome a probe
 * can produce.
 *
 * <p>Instances are only created via the two factory methods {@link #up()} and
 * {@link #down(String)} so the invariant "UP has no error, DOWN normalizes null to empty
 * string" is centralized.
 */
public record ProbeOutcome(Status status, String errorMessage) {

    public enum Status {
        UP,
        DOWN
    }

    /**
     * Build a successful outcome. {@code errorMessage} is always {@code null} for UP.
     */
    public static ProbeOutcome up() {
        return new ProbeOutcome(Status.UP, null);
    }

    /**
     * Build a failed outcome with the given human-readable error message.
     * Normalizes {@code null} to the empty string so the message can be compared with
     * {@link String#equals(Object)} without NPEs in the WARN rate-limit path.
     */
    public static ProbeOutcome down(String errorMessage) {
        return new ProbeOutcome(Status.DOWN, errorMessage == null ? "" : errorMessage);
    }
}
