package org.poscompiler.liverflow.shared;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration for the pipeline REST layer. All three keys are optional with sensible
 * defaults so a deployment that doesn't touch them still exposes {@code /api/pipeline/**}
 * with CORS off, default page size 50, and hard cap page size 200.
 *
 * <ul>
 *   <li>{@code monitor.api.cors-origins} — comma-separated list of allowed origins for
 *       {@code /api/pipeline/**}. Empty / absent = CORS disabled (no headers added at all,
 *       same policy as {@code /actuator/health} today). Does NOT apply to {@code /actuator/**}.</li>
 *   <li>{@code monitor.api.default-page-size} — page size used when the request omits
 *       {@code pageSize}. Default {@value #DEFAULT_PAGE_SIZE}.</li>
 *   <li>{@code monitor.api.max-page-size} — hard cap applied to {@code pageSize} even if
 *       the client asks for more; the response envelope reports the clamped value.
 *       Default {@value #DEFAULT_MAX_PAGE_SIZE}.</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "monitor.api")
public class PipelineRestProperties {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int DEFAULT_MAX_PAGE_SIZE = 200;

    /** Allowed CORS origins for {@code /api/pipeline/**}; empty = CORS off. */
    private List<String> corsOrigins = List.of();

    /** Default page size when a request doesn't specify one. */
    private int defaultPageSize = DEFAULT_PAGE_SIZE;

    /** Hard cap applied to the client-requested page size. */
    private int maxPageSize = DEFAULT_MAX_PAGE_SIZE;

    public List<String> getCorsOrigins() {
        return corsOrigins;
    }

    public void setCorsOrigins(List<String> corsOrigins) {
        this.corsOrigins = corsOrigins == null ? List.of() : corsOrigins;
    }

    public int getDefaultPageSize() {
        return defaultPageSize;
    }

    public void setDefaultPageSize(int defaultPageSize) {
        this.defaultPageSize = defaultPageSize;
    }

    public int getMaxPageSize() {
        return maxPageSize;
    }

    public void setMaxPageSize(int maxPageSize) {
        this.maxPageSize = maxPageSize;
    }

    /**
     * Resolve the effective page size given a client-requested value:
     * {@code null} → {@link #defaultPageSize}, negative/zero → {@link #defaultPageSize},
     * {@code > maxPageSize} → clamped to {@link #maxPageSize}.
     */
    public int resolvePageSize(Integer requested) {
        if (requested == null || requested <= 0) {
            return defaultPageSize;
        }
        return Math.min(requested, maxPageSize);
    }
}
