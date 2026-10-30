package org.poscompiler.liverflow.shared.util;

import java.time.Instant;
import java.time.ZoneId;

/**
 * Immutable record that stores one external timestamp normalized for cross-source comparison.
 *
 * <p>Fields:
 * <ul>
 *   <li>{@code raw} — the original string as it arrived upstream, preserved verbatim so no
 *       precision is lost (Mongo truncates to milliseconds; the raw XML may bring 7 decimals).
 *       Also lets the value be recomputed if the assumed {@link #zone} turns out to be wrong.</li>
 *   <li>{@code utc} — the single comparable instant. Every query, index and sort should use
 *       this field, never {@code raw}.</li>
 *   <li>{@code zone} — the {@link ZoneId} actually used to interpret {@code raw}. For strings
 *       that already carry an offset it's the offset itself (e.g. {@code Z} / {@code -06:00});
 *       for naive strings it's the configured zone of the source they came from.</li>
 *   <li>{@code skewMs} — difference in milliseconds between {@code utc} and the Pub/Sub
 *       {@code publishTime} of the enclosing message, so a wrong zone or a drifting clock
 *       surfaces per-document (expected range: a few hundred ms; a 6-hour mismatch surfaces
 *       as ~21,600,000). Nullable only when no reference {@code publishTime} is available.</li>
 * </ul>
 *
 * <p>Instances are produced by {@link TimestampNormalizer}; this record carries no parsing
 * logic itself, so unit tests can construct it directly.
 */
public record NormalizedTimestamp(String raw, Instant utc, ZoneId zone, Long skewMs) {
}
