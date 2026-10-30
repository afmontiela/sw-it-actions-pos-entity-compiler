package org.poscompiler.liverflow.shared.core.port.in;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.PipelineStage;

/**
 * Pure unit coverage of {@link EventListCriteria} — compact constructor invariants:
 * (a) nullable/blank normalisation of {@code correlationId} + {@code listener},
 * (b) clamping of {@code page} + {@code pageSize},
 * (c) "at least one filter" invariant (Fase 6 design D5).
 */
class EventListCriteriaTest {

    @Test
    void acceptsCorrelationIdOnly() {
        assertDoesNotThrow(() -> new EventListCriteria("cid-1", null, null, null, null, 0, 50));
    }

    @Test
    void acceptsListenerOnly() {
        assertDoesNotThrow(() -> new EventListCriteria(null, "gcs-upload", null, null, null, 0, 50));
    }

    @Test
    void acceptsStageOnly() {
        assertDoesNotThrow(() -> new EventListCriteria(null, null, PipelineStage.ORCHESTRATOR,
                null, null, 0, 50));
    }

    @Test
    void acceptsAllFilters() {
        EventListCriteria c = new EventListCriteria("cid-1", "orchestrator-exrates",
                PipelineStage.ORCHESTRATOR, null, null, 0, 50);
        assertEquals("cid-1", c.correlationId());
        assertEquals("orchestrator-exrates", c.listener());
        assertEquals(PipelineStage.ORCHESTRATOR, c.stage());
    }

    @Test
    void rejectsEmptyFilters() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new EventListCriteria(null, null, null, null, null, 0, 50));
        assertTrue(ex.getMessage().contains("at least one of"), ex.getMessage());
        assertTrue(ex.getMessage().contains("correlationId"), ex.getMessage());
        assertTrue(ex.getMessage().contains("listener"), ex.getMessage());
        assertTrue(ex.getMessage().contains("stage"), ex.getMessage());
    }

    @Test
    void treatsBlankListenerAndCorrelationIdAsNull() {
        // "" and "   " alongside a null stage should fail the invariant exactly like 3 nulls.
        assertThrows(IllegalArgumentException.class,
                () -> new EventListCriteria("", "   ", null, null, null, 0, 50));

        // ...but a blank correlationId with a valid listener should PASS and normalise the
        // blank field to null.
        EventListCriteria c = new EventListCriteria("", "my-listener", null, null, null, 0, 50);
        assertNull(c.correlationId(), "blank correlationId must normalise to null");
        assertEquals("my-listener", c.listener());
    }

    @Test
    void normalizesPageToZero() {
        EventListCriteria c = new EventListCriteria("cid-1", null, null, null, null, -1, 50);
        assertEquals(0, c.page());
    }

    @Test
    void normalizesPageSizeToOne() {
        EventListCriteria c = new EventListCriteria("cid-1", null, null, null, null, 0, 0);
        assertEquals(1, c.pageSize(),
                "pageSize of 0 must normalise to 1 (upper clamp is REST controller's job)");
    }
}
