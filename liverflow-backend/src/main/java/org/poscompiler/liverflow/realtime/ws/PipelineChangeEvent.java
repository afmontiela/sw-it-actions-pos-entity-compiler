package org.poscompiler.liverflow.realtime.ws;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Immutable change-notification frame emitted on {@code /ws/pipeline}. Three shapes are
 * supported, distinguished by the {@link #type()} field:
 *
 * <ul>
 *   <li>{@code run.created} — first time a {@code pipelineRuns._id} appears. Fields:
 *       {@code type}, {@code correlationId}, {@code updatedAt}.</li>
 *   <li>{@code run.updated} — any subsequent change to an existing run. Same fields as
 *       above.</li>
 *   <li>{@code item.updated} — any create/update on a {@code pipelineItems} document.
 *       Fields: {@code type}, {@code fileName}, {@code correlationId}, {@code updatedAt}.</li>
 * </ul>
 *
 * <p>The payload is deliberately minimal — only identifiers plus a timestamp — so that
 * the REST layer stays the single source of truth for the full DTO shape. See
 * {@code openspec/.../add-monitor-realtime-websocket/design.md D2}.
 *
 * <p>{@code updatedAt} is a pre-formatted ISO-8601 UTC string (with {@code Z} suffix),
 * not an {@code Instant}, so JSON serialization is independent of which Jackson time
 * module happens to be registered. The three factory methods ({@link #runCreated},
 * {@link #runUpdated}, {@link #itemUpdated}) all read {@link Clock#systemUTC()} by default;
 * tests may inject a fixed {@link Clock} via the overload.
 */
@JsonInclude(Include.NON_NULL)
@JsonPropertyOrder({"type", "fileName", "correlationId", "updatedAt"})
public record PipelineChangeEvent(
        String type,
        String fileName,
        String correlationId,
        String updatedAt) {

    public static final String TYPE_RUN_CREATED = "run.created";
    public static final String TYPE_RUN_UPDATED = "run.updated";
    public static final String TYPE_ITEM_UPDATED = "item.updated";

    public static final String TOPIC_RUNS = "runs";
    public static final String TOPIC_ITEMS = "items";
    /**
     * Topic for external-health frames ({@link ExternalHealthChangedEvent},
     * {@link ExternalHealthSnapshotEvent}). Defined here so all 3 topic constants live
     * next to each other even though the external-health frames are serialized through
     * their own record types rather than this one. See
     * {@code add-monitor-estate-manager-healthcheck} design D2.
     */
    public static final String TOPIC_EXTERNAL_HEALTH = "external-health";

    public static PipelineChangeEvent runCreated(String correlationId) {
        return runCreated(correlationId, Clock.systemUTC());
    }

    public static PipelineChangeEvent runCreated(String correlationId, Clock clock) {
        return new PipelineChangeEvent(TYPE_RUN_CREATED, null, correlationId, nowIso(clock));
    }

    public static PipelineChangeEvent runUpdated(String correlationId) {
        return runUpdated(correlationId, Clock.systemUTC());
    }

    public static PipelineChangeEvent runUpdated(String correlationId, Clock clock) {
        return new PipelineChangeEvent(TYPE_RUN_UPDATED, null, correlationId, nowIso(clock));
    }

    public static PipelineChangeEvent itemUpdated(String fileName, String correlationId) {
        return itemUpdated(fileName, correlationId, Clock.systemUTC());
    }

    public static PipelineChangeEvent itemUpdated(String fileName, String correlationId, Clock clock) {
        return new PipelineChangeEvent(TYPE_ITEM_UPDATED, fileName, correlationId, nowIso(clock));
    }

    /**
     * Which broadcaster topic this event belongs to. {@code run.*} ⇒ {@link #TOPIC_RUNS},
     * {@code item.*} ⇒ {@link #TOPIC_ITEMS}. Used by
     * {@link org.poscompiler.liverflow.realtime.infra.PipelineChangeBroadcasterAdapter}
     * to pick the fan-out set.
     */
    public String topic() {
        if (type == null) {
            throw new IllegalStateException("PipelineChangeEvent.type cannot be null");
        }
        if (type.startsWith("run.")) {
            return TOPIC_RUNS;
        }
        if (type.startsWith("item.")) {
            return TOPIC_ITEMS;
        }
        throw new IllegalStateException("Unknown PipelineChangeEvent.type: " + type);
    }

    private static String nowIso(Clock clock) {
        Instant now = Instant.now(clock);
        return DateTimeFormatter.ISO_INSTANT.format(now);
    }
}
