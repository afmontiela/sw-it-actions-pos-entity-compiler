package org.poscompiler.liverflow.query.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.poscompiler.liverflow.shared.MonitorPricesProperties;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunCounter;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort.PriceBatchSummary;
import org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException;

/**
 * Pure Mockito coverage of {@link QueryPipelineRunService} — no Spring context, no Mongo.
 * Verifies the delegation contract to the outbound ports, precondition enforcement in
 * {@code listItemsOfRun}, and reconciliation of {@code prices} runs against {@code priceBatches}.
 */
class QueryPipelineRunServiceTest {

    private PipelineRunRepositoryPort runPort;
    private PipelineItemRepositoryPort itemPort;
    private PriceParserReadRepositoryPort priceParserReadPort;
    private DomainEventPublisherPort eventPublisher;
    private MonitorPricesProperties pricesProperties;
    private QueryPipelineRunService service;

    @BeforeEach
    void setUp() {
        runPort = mock(PipelineRunRepositoryPort.class);
        itemPort = mock(PipelineItemRepositoryPort.class);
        priceParserReadPort = mock(PriceParserReadRepositoryPort.class);
        eventPublisher = mock(DomainEventPublisherPort.class);
        pricesProperties = new MonitorPricesProperties();
        pricesProperties.setNoChangesGraceMs(15_000L);
        service = new QueryPipelineRunService(
                runPort, itemPort, priceParserReadPort, eventPublisher, pricesProperties);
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

    // -- Prices reconciliation -------------------------------------------------------

    @Test
    void pricesDispatchedRunPastGracePeriodWithZeroBatchesReconcilesToCompleted() {
        Instant twentySecondsAgo = Instant.now().minusSeconds(20);
        PipelineRun.Chunk chunk = new PipelineRun.Chunk(0, 1, 1, 5, "gs://bkt/prices/f.dat", "m-1");
        PipelineRun.Counters counters = new PipelineRun.Counters(5, 0, 0, 0);
        PipelineRun run = new PipelineRun(
                "corr-dup-1",
                "prices",
                null,
                List.of(chunk),
                counters,
                PipelineRunStatus.DISPATCHED,
                twentySecondsAgo,
                twentySecondsAgo,
                twentySecondsAgo,
                null);
        when(runPort.findById("corr-dup-1")).thenReturn(Optional.of(run));
        when(priceParserReadPort.findBatchesByCorrelationId("corr-dup-1")).thenReturn(List.of());

        Optional<PipelineRun> result = service.findById("corr-dup-1");

        assertTrue(result.isPresent());
        PipelineRun reconciled = result.get();
        assertEquals(PipelineRunStatus.COMPLETED, reconciled.status());
        assertNotNull(reconciled.completedAt());
        assertEquals(0, reconciled.counters().parsed());
        assertEquals(0, reconciled.counters().responded());
        assertEquals(0, reconciled.counters().accepted());
        assertEquals(5, reconciled.counters().expectedItems());

        verify(runPort).updateStatus(eq("corr-dup-1"), eq(PipelineRunStatus.COMPLETED), any(Instant.class));
        verify(eventPublisher).runUpdated("corr-dup-1");
    }

    @Test
    void pricesDispatchedRunWithinGracePeriodRemainsDispatchedWithoutQueryingPriceBatches() {
        Instant twoSecondsAgo = Instant.now().minusSeconds(2);
        PipelineRun.Chunk chunk = new PipelineRun.Chunk(0, 1, 1, 5, "gs://bkt/prices/f.dat", "m-1");
        PipelineRun.Counters counters = new PipelineRun.Counters(5, 0, 0, 0);
        PipelineRun run = new PipelineRun(
                "corr-fresh-1",
                "prices",
                null,
                List.of(chunk),
                counters,
                PipelineRunStatus.DISPATCHED,
                twoSecondsAgo,
                twoSecondsAgo,
                twoSecondsAgo,
                null);
        when(runPort.findById("corr-fresh-1")).thenReturn(Optional.of(run));

        Optional<PipelineRun> result = service.findById("corr-fresh-1");

        assertTrue(result.isPresent());
        assertEquals(PipelineRunStatus.DISPATCHED, result.get().status());
        verify(priceParserReadPort, never()).findBatchesByCorrelationId(any());
        verify(runPort, never()).updateStatus(any(), any(), any());
    }

    @Test
    void pricesDispatchedRunWithExistingPriceBatchesSyncsItemsAndTransitionsToInProgress() {
        Instant twentySecondsAgo = Instant.now().minusSeconds(20);
        PipelineRun.Chunk chunk = new PipelineRun.Chunk(0, 1, 1, 5, "gs://bkt/prices/f.dat", "m-1");
        PipelineRun.Counters counters = new PipelineRun.Counters(5, 0, 0, 0);
        PipelineRun run = new PipelineRun(
                "corr-batches-1",
                "prices",
                null,
                List.of(chunk),
                counters,
                PipelineRunStatus.DISPATCHED,
                twentySecondsAgo,
                twentySecondsAgo,
                twentySecondsAgo,
                null);
        PriceBatchSummary b0 = new PriceBatchSummary(
                "corr-batches-1", "price-batch-0-0.xml", "corr-batches-1:0:0",
                "gs://bkt/prices/f.dat", 0, 0, 3, List.of("1", "2", "3"),
                "PUBLISHED", twentySecondsAgo, twentySecondsAgo);
        PriceBatchSummary b1 = new PriceBatchSummary(
                "corr-batches-1", "price-batch-0-1.xml", "corr-batches-1:0:1",
                "gs://bkt/prices/f.dat", 0, 1, 2, List.of("4", "5"),
                "PUBLISHED", twentySecondsAgo, twentySecondsAgo);
        when(runPort.findById("corr-batches-1")).thenReturn(Optional.of(run));
        when(priceParserReadPort.findBatchesByCorrelationId("corr-batches-1")).thenReturn(List.of(b0, b1));

        Optional<PipelineRun> result = service.findById("corr-batches-1");

        assertTrue(result.isPresent());
        PipelineRun reconciled = result.get();
        assertEquals(PipelineRunStatus.IN_PROGRESS, reconciled.status());
        assertEquals(2, reconciled.counters().parsed());
        verify(itemPort).ensureFromPriceBatchSummary(b0);
        verify(itemPort).ensureFromPriceBatchSummary(b1);
        verify(runPort).incrementCounter(eq("corr-batches-1"), eq(PipelineRunCounter.PARSED), eq(2), any(Instant.class));
        verify(eventPublisher).runUpdated("corr-batches-1");
    }

    @Test
    void listReconcilesEligiblePricesRunsInPage() {
        Instant twentySecondsAgo = Instant.now().minusSeconds(20);
        PipelineRun.Chunk chunk = new PipelineRun.Chunk(0, 1, 1, 5, "gs://bkt/prices/f.dat", "m-1");
        PipelineRun.Counters counters = new PipelineRun.Counters(5, 0, 0, 0);
        PipelineRun dupRun = new PipelineRun(
                "corr-dup-list",
                "prices",
                null,
                List.of(chunk),
                counters,
                PipelineRunStatus.DISPATCHED,
                twentySecondsAgo,
                twentySecondsAgo,
                twentySecondsAgo,
                null);
        RunListCriteria criteria = new RunListCriteria(null, "prices", null, null, 0, 50);
        when(runPort.findRuns(criteria)).thenReturn(new PageOf<>(List.of(dupRun), 1L, 0, 50));
        when(priceParserReadPort.findBatchesByCorrelationId("corr-dup-list")).thenReturn(List.of());

        PageOf<PipelineRun> page = service.list(criteria);

        assertEquals(1, page.items().size());
        assertEquals(PipelineRunStatus.COMPLETED, page.items().get(0).status());
        verify(runPort).updateStatus(eq("corr-dup-list"), eq(PipelineRunStatus.COMPLETED), any(Instant.class));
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
