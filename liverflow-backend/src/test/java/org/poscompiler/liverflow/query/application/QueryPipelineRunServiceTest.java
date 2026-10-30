package org.poscompiler.liverflow.query.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException;

/**
 * Pure Mockito coverage of {@link QueryPipelineRunService} — no Spring context, no Mongo.
 * Verifies the delegation contract to the two outbound ports + the precondition
 * enforcement in {@code listItemsOfRun}.
 */
class QueryPipelineRunServiceTest {

    private PipelineRunRepositoryPort runPort;
    private PipelineItemRepositoryPort itemPort;
    private QueryPipelineRunService service;

    @BeforeEach
    void setUp() {
        runPort = mock(PipelineRunRepositoryPort.class);
        itemPort = mock(PipelineItemRepositoryPort.class);
        service = new QueryPipelineRunService(runPort, itemPort);
    }

    @Test
    void findByIdDelegatesToPort() {
        PipelineRun run = sampleRun("cid-1");
        when(runPort.findById("cid-1")).thenReturn(Optional.of(run));

        Optional<PipelineRun> result = service.findById("cid-1");

        assertTrue(result.isPresent());
        assertSame(run, result.get());
    }

    @Test
    void findByIdReturnsEmptyWhenPortReturnsEmpty() {
        when(runPort.findById("missing")).thenReturn(Optional.empty());

        assertTrue(service.findById("missing").isEmpty());
    }

    @Test
    void listDelegatesToPort() {
        RunListCriteria criteria = new RunListCriteria(null, "exrates", null, null, 0, 50);
        PageOf<PipelineRun> page = new PageOf<>(List.of(sampleRun("cid-1")), 1L, 0, 50);
        when(runPort.findRuns(criteria)).thenReturn(page);

        PageOf<PipelineRun> result = service.list(criteria);

        assertSame(page, result);
    }

    @Test
    void listPassesCriteriaUnchanged() {
        RunListCriteria criteria = new RunListCriteria(
                PipelineRunStatus.COMPLETED, "exrates", null, null, 2, 25);
        when(runPort.findRuns(any(RunListCriteria.class)))
                .thenReturn(new PageOf<>(List.of(), 0L, 2, 25));

        service.list(criteria);

        ArgumentCaptor<RunListCriteria> captor = ArgumentCaptor.forClass(RunListCriteria.class);
        verify(runPort).findRuns(captor.capture());
        assertSame(criteria, captor.getValue(),
                "service must forward the criteria unchanged; no re-wrapping");
    }

    @Test
    void listItemsOfRunDelegatesWhenRunExists() {
        PipelineRun run = sampleRun("cid-1");
        ItemListCriteria criteria = new ItemListCriteria(null, 0, 50);
        PageOf<PipelineItem> page = new PageOf<>(List.of(), 0L, 0, 50);
        when(runPort.findById("cid-1")).thenReturn(Optional.of(run));
        when(itemPort.findItemsByRun(eq("cid-1"), any(ItemListCriteria.class))).thenReturn(page);

        PageOf<PipelineItem> result = service.listItemsOfRun("cid-1", criteria);

        assertSame(page, result);
        verify(itemPort).findItemsByRun(eq("cid-1"), any(ItemListCriteria.class));
    }

    @Test
    void listItemsOfRunThrowsWhenRunMissing() {
        when(runPort.findById("ghost")).thenReturn(Optional.empty());

        PipelineRunNotFoundException ex = assertThrows(PipelineRunNotFoundException.class,
                () -> service.listItemsOfRun("ghost", new ItemListCriteria(null, 0, 50)));
        assertEquals("ghost", ex.correlationId());
        assertTrue(ex.getMessage().contains("ghost"), ex.getMessage());
    }

    @Test
    void listItemsOfRunDoesNotCallItemPortWhenRunMissing() {
        when(runPort.findById("ghost")).thenReturn(Optional.empty());

        assertThrows(PipelineRunNotFoundException.class,
                () -> service.listItemsOfRun("ghost", new ItemListCriteria(null, 0, 50)));

        verify(itemPort, never()).findItemsByRun(any(String.class), any(ItemListCriteria.class));
    }

    private static PipelineRun sampleRun(String correlationId) {
        return new PipelineRun(
                correlationId,
                "exrates",
                /* source */ null,
                /* chunks */ List.of(),
                /* counters */ null,
                PipelineRunStatus.COMPLETED,
                /* uploadedAt */ null,
                /* dispatchedAt */ null,
                /* lastEventAt */ null,
                /* completedAt */ null);
    }
}
