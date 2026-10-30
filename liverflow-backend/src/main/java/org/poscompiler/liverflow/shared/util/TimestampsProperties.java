package org.poscompiler.liverflow.shared.util;

import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code @ConfigurationProperties} binding for {@code monitor.timestamps.zones.*} in
 * {@code application.yml}. Maps each known upstream source (e.g. {@code orchestrator},
 * {@code parser-xml}) to the {@link ZoneId} that must be used when it emits timestamps
 * without an explicit offset.
 *
 * <p>Example configuration:
 * <pre>
 * monitor:
 *   timestamps:
 *     zones:
 *       orchestrator: America/Mexico_City
 *       parser-xml:   UTC
 * </pre>
 *
 * <p>Sources not listed here will cause {@link TimestampNormalizer} to throw
 * {@link IllegalArgumentException} when it sees a naive timestamp from them — never fall
 * back to the JVM default zone, so a misconfigured deployment is always loud.
 */
@ConfigurationProperties("monitor.timestamps")
public class TimestampsProperties {

    private Map<String, ZoneId> zones = new LinkedHashMap<>();

    public Map<String, ZoneId> getZones() {
        return zones;
    }

    public void setZones(Map<String, ZoneId> zones) {
        this.zones = zones;
    }
}
