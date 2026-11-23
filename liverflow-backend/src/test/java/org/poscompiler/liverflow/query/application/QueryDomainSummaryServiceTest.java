package org.poscompiler.liverflow.query.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.poscompiler.liverflow.shared.core.model.DomainDefinition;
import org.poscompiler.liverflow.shared.core.model.DomainRunCounters;
import org.poscompiler.liverflow.shared.core.model.DomainSummary;
import org.poscompiler.liverflow.shared.core.model.EntityStatusCount;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;

class QueryDomainSummaryServiceTest {

    private static final DomainDefinition SERVICIOS_RETAIL = new DomainDefinition(
            "servicios-retail",
            "Servicios Retail",
            "Microservicios de entity-compiler",
            List.of("exrates", "exchangerate", "user", "store", "commercialhierarchy", "letters", "prices"),
            List.of("estate-manager"),
            true);

    private static final DomainDefinition TENDERS = new DomainDefinition(
            "tenders",
            "Tenders",
            "Medios de pago",
            List.of("tender", "card"),
            List.of("tenders-gateway"),
            false);

    @Test
    void mapsRunStatusesIntoInProgressCompletedFailedBuckets() {
        PipelineRunRepositoryPort repo = mock(PipelineRunRepositoryPort.class);
        when(repo.countRunsByEntityAndStatus()).thenReturn(List.of(
                new EntityStatusCount("exrates", PipelineRunStatus.UPLOADED, 1),
                new EntityStatusCount("user", PipelineRunStatus.DISPATCHED, 2),
                new EntityStatusCount("store", PipelineRunStatus.IN_PROGRESS, 3),
                new EntityStatusCount("exchangerate", PipelineRunStatus.COMPLETED, 10),
                new EntityStatusCount("letters", PipelineRunStatus.PARTIAL, 4),
                new EntityStatusCount("commercialhierarchy", PipelineRunStatus.STALLED, 5),
                new EntityStatusCount("prices", PipelineRunStatus.CONTROL_MISMATCH, 2)));

        QueryDomainSummaryService service = new QueryDomainSummaryService(List.of(SERVICIOS_RETAIL), repo);

        List<DomainSummary> summaries = service.listDomainSummaries();

        assertEquals(1, summaries.size());
        DomainSummary retail = summaries.get(0);
        assertEquals("servicios-retail", retail.id());
        assertEquals("Servicios Retail", retail.name());
        assertEquals(new DomainRunCounters(6, 10, 11, 27), retail.counters());
    }

    @Test
    void fallsBackToDefaultDomainWhenEntityIsNullOrUnmappedAndMatchesCaseInsensitively() {
        PipelineRunRepositoryPort repo = mock(PipelineRunRepositoryPort.class);
        when(repo.countRunsByEntityAndStatus()).thenReturn(List.of(
                new EntityStatusCount(null, PipelineRunStatus.IN_PROGRESS, 2),
                new EntityStatusCount("legacy-unknown-entity", PipelineRunStatus.COMPLETED, 3),
                new EntityStatusCount("EXRATES", PipelineRunStatus.COMPLETED, 4),
                new EntityStatusCount("TENDER", PipelineRunStatus.PARTIAL, 1),
                new EntityStatusCount("card", PipelineRunStatus.IN_PROGRESS, 5)));

        QueryDomainSummaryService service = new QueryDomainSummaryService(
                List.of(SERVICIOS_RETAIL, TENDERS), repo);

        List<DomainSummary> summaries = service.listDomainSummaries();

        assertEquals(2, summaries.size());
        DomainSummary retail = summaries.get(0);
        DomainSummary tenders = summaries.get(1);

        assertEquals("servicios-retail", retail.id());
        assertEquals(new DomainRunCounters(2, 7, 0, 9), retail.counters());

        assertEquals("tenders", tenders.id());
        assertEquals(new DomainRunCounters(5, 0, 1, 6), tenders.counters());
    }

    @Test
    void returnsZeroCountersForConfiguredDomainsWhenRepositoryIsEmpty() {
        PipelineRunRepositoryPort repo = mock(PipelineRunRepositoryPort.class);
        when(repo.countRunsByEntityAndStatus()).thenReturn(List.of());

        QueryDomainSummaryService service = new QueryDomainSummaryService(
                List.of(SERVICIOS_RETAIL, TENDERS), repo);

        List<DomainSummary> summaries = service.listDomainSummaries();

        assertEquals(2, summaries.size());
        assertEquals(DomainRunCounters.ZERO, summaries.get(0).counters());
        assertEquals(DomainRunCounters.ZERO, summaries.get(1).counters());
    }
}
