package org.poscompiler.liverflow.shared.util;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.Objects;

import org.springframework.stereotype.Component;

/**
 * Converts upstream timestamp strings into {@link NormalizedTimestamp} values ready to
 * store in Mongo. The parser is deliberately strict about zones:
 *
 * <ul>
 *   <li>If the string carries an offset (anything that parses as {@link OffsetDateTime} —
 *       e.g. {@code 2026-10-13T17:19:09.957Z} or {@code 2026-10-13T11:19:09-06:00}),
 *       that offset wins; the configured zone for the source is ignored.</li>
 *   <li>If the string is naive ({@link LocalDateTime} only — e.g. the orchestrator's
 *       {@code 2026-10-13T11:19:09.7533341} or the parser XML's {@code 2026-10-13T17:19:10.58715}),
 *       the zone is taken from {@link TimestampsProperties}. A source that is not mapped
 *       raises {@link IllegalArgumentException} — never fall back to {@link ZoneId#systemDefault()}.</li>
 * </ul>
 *
 * <p>{@code publishTime} is optional. When present, {@code skewMs} on the returned
 * {@link NormalizedTimestamp} is {@code normalizedUtc - publishTime} in milliseconds; a
 * value far from zero reveals a wrong source zone or a drifting clock upstream.
 */
@Component
public class TimestampNormalizer {

    private final TimestampsProperties properties;

    public TimestampNormalizer(TimestampsProperties properties) {
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    /**
     * Parse one upstream timestamp.
     *
     * @param raw          original string as received (never {@code null})
     * @param source       logical source key (must match a key under {@code monitor.timestamps.zones.*}
     *                     if {@code raw} is naive; ignored if {@code raw} carries an offset)
     * @param publishTime  Pub/Sub publish time of the enclosing message; may be {@code null}
     * @return parsed, UTC-normalized timestamp with provenance metadata
     * @throws IllegalArgumentException if {@code raw} is naive and {@code source} has no mapping
     */
    public NormalizedTimestamp normalize(String raw, String source, Instant publishTime) {
        Objects.requireNonNull(raw, "raw");
        TemporalAccessor parsed = DateTimeFormatter.ISO_DATE_TIME
                .parseBest(raw, OffsetDateTime::from, LocalDateTime::from);

        Instant utc;
        ZoneId zone;
        if (parsed instanceof OffsetDateTime odt) {
            utc = odt.toInstant();
            zone = odt.getOffset();
        } else {
            LocalDateTime ldt = (LocalDateTime) parsed;
            zone = properties.getZones().get(source);
            if (zone == null) {
                throw new IllegalArgumentException(
                        "No zone configured for timestamp source '" + source
                                + "'. Add it under monitor.timestamps.zones.* "
                                + "in application.yml. Never falls back to the JVM default zone.");
            }
            utc = ldt.atZone(zone).toInstant();
        }

        Long skewMs = publishTime == null ? null : Duration.between(publishTime, utc).toMillis();
        return new NormalizedTimestamp(raw, utc, zone, skewMs);
    }
}
