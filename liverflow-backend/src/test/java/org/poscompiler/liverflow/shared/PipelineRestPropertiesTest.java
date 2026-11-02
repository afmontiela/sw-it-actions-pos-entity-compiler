package org.poscompiler.liverflow.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Pure unit coverage of {@link PipelineRestProperties#resolvePageSize(Integer)} — the
 * single piece of actual logic on the properties bean. The field defaults and the
 * {@code @ConfigurationProperties} binding are exercised indirectly by every
 * {@code @SpringBootTest} that boots the full context.
 */
class PipelineRestPropertiesTest {

    @Test
    void defaultsWhenRequestedIsNull() {
        PipelineRestProperties p = new PipelineRestProperties();
        assertEquals(50, p.resolvePageSize(null));
    }

    @Test
    void defaultsWhenRequestedIsZeroOrNegative() {
        PipelineRestProperties p = new PipelineRestProperties();
        assertEquals(50, p.resolvePageSize(0));
        assertEquals(50, p.resolvePageSize(-1));
        assertEquals(50, p.resolvePageSize(-100));
    }

    @Test
    void honorsRequestedWhenBelowMax() {
        PipelineRestProperties p = new PipelineRestProperties();
        assertEquals(25, p.resolvePageSize(25));
    }

    @Test
    void clampsRequestedToMax() {
        PipelineRestProperties p = new PipelineRestProperties();
        assertEquals(200, p.resolvePageSize(500));
        assertEquals(200, p.resolvePageSize(Integer.MAX_VALUE));
    }

    @Test
    void respectsCustomDefaultAndMax() {
        PipelineRestProperties p = new PipelineRestProperties();
        p.setDefaultPageSize(10);
        p.setMaxPageSize(100);
        assertEquals(10, p.resolvePageSize(null));
        assertEquals(100, p.resolvePageSize(999));
        assertEquals(42, p.resolvePageSize(42));
    }

    @Test
    void defaultCorsOriginsIsEmpty() {
        PipelineRestProperties p = new PipelineRestProperties();
        assertTrue(p.getCorsOrigins().isEmpty());
    }

    @Test
    void acceptsExplicitCorsOrigins() {
        PipelineRestProperties p = new PipelineRestProperties();
        p.setCorsOrigins(List.of("http://a", "http://b"));
        assertEquals(2, p.getCorsOrigins().size());
    }
}
