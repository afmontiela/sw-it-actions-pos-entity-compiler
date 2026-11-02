package org.poscompiler.liverflow.probing.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

/**
 * Record contract + {@link ExternalEndpointStatus#initial(String)} factory.
 */
class ExternalEndpointStatusTest {

    @Test
    void initialReturnsUnknownWithNullTimestamps() {
        ExternalEndpointStatus s = ExternalEndpointStatus.initial("estate-manager");
        assertEquals("estate-manager", s.name());
        assertSame(ExternalEndpointStatus.Status.UNKNOWN, s.status());
        assertNull(s.lastCheckedAt());
        assertNull(s.changedAt());
    }

    @Test
    void statusEnumHasExactlyThreeValuesInExpectedOrder() {
        ExternalEndpointStatus.Status[] values = ExternalEndpointStatus.Status.values();
        assertEquals(3, values.length);
        assertSame(ExternalEndpointStatus.Status.UP, values[0]);
        assertSame(ExternalEndpointStatus.Status.DOWN, values[1]);
        assertSame(ExternalEndpointStatus.Status.UNKNOWN, values[2]);
    }
}
