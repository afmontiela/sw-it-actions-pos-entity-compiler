package org.poscompiler.liverflow.query.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.poscompiler.liverflow.shared.MonitorPricesProperties;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.PipelineRunCounter;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.in.ItemListCriteria;
import org.poscompiler.liverflow.shared.core.port.in.PageOf;
import org.poscompiler.liverflow.query.core.port.in.QueryPipelineRunUseCase;
import org.poscompiler.liverflow.shared.core.port.in.RunListCriteria;
import org.poscompiler.liverflow.shared.core.port.out.DomainEventPublisherPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineItemRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort;
import org.poscompiler.liverflow.shared.core.port.out.PriceParserReadRepositoryPort.PriceBatchSummary;
import org.poscompiler.liverflow.shared.core.service.PipelineRunNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Application service — implements {@link QueryPipelineRunUseCase} by delegating to the
 * outbound ports {@link PipelineRunRepositoryPort}, {@link PipelineItemRepositoryPort},
 * and {@link PriceParserReadRepositoryPort}.
 *
 * <p>For {@code prices} runs that remain in {@link PipelineRunStatus#DISPATCHED} past
 * {@code monitor.prices.no-changes-grace-ms} with all expected chunks received and
 * {@code parsed == 0}, reconciles against {@code priceBatches} by {@code correlationId}:
 * <ul>
 *   <li>If {@code 0} batches were generated (all SKUs were already up-to-date/duplicated
 *       in DB), transitions the run to {@link PipelineRunStatus#COMPLETED}.</li>
 *   <li>If {@code B > 0} batches exist in {@code priceBatches}, synchronizes missing
 *       {@link PipelineItem} documents and {@code counters.parsed}, reconciling the run
 *       status accordingly.</li>
 * </ul>
 */
@Service
public class QueryPipelineRunService implements QueryPipelineRunUseCase {

    private final PipelineRunRepositoryPort runPort;
    private final PipelineItemRepositoryPort itemPort;
    private final PriceParserReadRepositoryPort priceParserReadPort;
    private final DomainEventPublisherPort eventPublisher;
    private final MonitorPricesProperties pricesProperties;

    public QueryPipelineRunService(PipelineRunRepositoryPort runPort,
                                   PipelineItemRepositoryPort itemPort) {
        this(runPort, itemPort, null, null, new MonitorPricesProperties());
    }

    @Autowired
    public QueryPipelineRunService(PipelineRunRepositoryPort runPort,
                                   PipelineItemRepositoryPort itemPort,
                                   PriceParserReadRepositoryPort priceParserReadPort,
                                   DomainEventPublisherPort eventPublisher,
                                   MonitorPricesProperties pricesProperties) {
        this.runPort = runPort;
        this.itemPort = itemPort;
        this.priceParserReadPort = priceParserReadPort;
        this.eventPublisher = eventPublisher;
        this.pricesProperties = pricesProperties != null ? pricesProperties : new MonitorPricesProperties();
    }

    @Override
    public Optional<PipelineRun> findById(String correlationId) {
        return runPort.findById(correlationId)
                .map(this::reconcilePricesRunIfEligible);
    }

    @Override
    public PageOf<PipelineRun> list(RunListCriteria criteria) {
        PageOf<PipelineRun> page = runPort.findRuns(criteria);
        if (page == null || page.items() == null || page.items().isEmpty()) {
            return page;
        }
        boolean anyReconciled = false;
        List<PipelineRun> reconciledItems = new ArrayList<>(page.items().size());
        for (PipelineRun run : page.items()) {
            PipelineRun reconciled = reconcilePricesRunIfEligible(run);
            if (reconciled != run) {
                anyReconciled = true;
            }
            reconciledItems.add(reconciled);
        }
        if (!anyReconciled) {
            return page;
        }
        return new PageOf<>(List.copyOf(reconciledItems), page.totalCount(), page.page(), page.pageSize());
    }

    @Override
    public PageOf<PipelineItem> listItemsOfRun(String correlationId, ItemListCriteria criteria) {
        PipelineRun run = runPort.findById(correlationId)
                .orElseThrow(() -> new PipelineRunNotFoundException(correlationId));
        reconcilePricesRunIfEligible(run);
        return itemPort.findItemsByRun(correlationId, criteria);
    }

    private PipelineRun reconcilePricesRunIfEligible(PipelineRun run) {
        if (run == null || priceParserReadPort == null || !isPricesEntity(run.entity())) {
            return run;
        }
        if (!allExpectedChunksReceived(run)) {
            return run;
        }

        PipelineRun.Counters counters = run.counters();
        int parsed = counters != null && counters.parsed() != null ? counters.parsed() : 0;
        int responded = counters != null && counters.responded() != null ? counters.responded() : 0;
        int accepted = counters != null && counters.accepted() != null ? counters.accepted() : 0;
        Integer expectedItems = counters != null ? counters.expectedItems() : null;

        if (run.status() == PipelineRunStatus.DISPATCHED && parsed == 0) {
            if (!gracePeriodElapsed(run)) {
                return run;
            }
            List<PriceBatchSummary> batches = priceParserReadPort.findBatchesByCorrelationId(run.correlationId());
            Instant now = Instant.now();
            if (batches == null || batches.isEmpty()) {
                runPort.updateStatus(run.correlationId(), PipelineRunStatus.COMPLETED, now);
                if (eventPublisher != null) {
                    eventPublisher.runUpdated(run.correlationId());
                }
                PipelineRun.Counters finalCounters = counters != null
                        ? new PipelineRun.Counters(expectedItems, 0, 0, 0)
                        : new PipelineRun.Counters(0, 0, 0, 0);
                return new PipelineRun(
                        run.correlationId(),
                        run.entity(),
                        run.source(),
                        run.chunks(),
                        finalCounters,
                        PipelineRunStatus.COMPLETED,
                        run.uploadedAt(),
                        run.dispatchedAt(),
                        run.lastEventAt(),
                        now);
            }
            return syncDiscoveredBatchesAndReconcile(run, batches, parsed, responded, accepted, expectedItems, now);
        }

        if (run.status() == PipelineRunStatus.IN_PROGRESS && parsed > 0 && responded >= parsed) {
            List<PriceBatchSummary> batches = priceParserReadPort.findBatchesByCorrelationId(run.correlationId());
            Instant now = Instant.now();
            int totalBatches = batches != null ? Math.max(parsed, batches.size()) : parsed;
            if (batches != null && batches.size() > parsed) {
                return syncDiscoveredBatchesAndReconcile(run, batches, parsed, responded, accepted, expectedItems, now);
            }
            if (responded >= totalBatches) {
                PipelineRunStatus nextStatus = accepted >= totalBatches
                        ? PipelineRunStatus.COMPLETED
                        : PipelineRunStatus.PARTIAL;
                runPort.updateStatus(run.correlationId(), nextStatus, now);
                if (eventPublisher != null) {
                    eventPublisher.runUpdated(run.correlationId());
                }
                return new PipelineRun(
                        run.correlationId(),
                        run.entity(),
                        run.source(),
                        run.chunks(),
                        run.counters(),
                        nextStatus,
                        run.uploadedAt(),
                        run.dispatchedAt(),
                        run.lastEventAt(),
                        now);
            }
        }

        return run;
    }

    private PipelineRun syncDiscoveredBatchesAndReconcile(PipelineRun run,
                                                          List<PriceBatchSummary> batches,
                                                          int parsed,
                                                          int responded,
                                                          int accepted,
                                                          Integer expectedItems,
                                                          Instant now) {
        for (PriceBatchSummary batch : batches) {
            itemPort.ensureFromPriceBatchSummary(batch);
        }
        int newParsed = Math.max(parsed, batches.size());
        int delta = newParsed - parsed;
        if (delta > 0) {
            runPort.incrementCounter(run.correlationId(), PipelineRunCounter.PARSED, delta, now);
        }
        PipelineRunStatus nextStatus = PipelineRunStatus.IN_PROGRESS;
        Instant completedAt = null;
        if (newParsed > 0 && responded >= newParsed) {
            nextStatus = accepted >= newParsed
                    ? PipelineRunStatus.COMPLETED
                    : PipelineRunStatus.PARTIAL;
            completedAt = now;
            runPort.updateStatus(run.correlationId(), nextStatus, completedAt);
        } else if (delta == 0 && run.status() == PipelineRunStatus.DISPATCHED) {
            runPort.updateStatus(run.correlationId(), PipelineRunStatus.IN_PROGRESS, null);
        }
        if (eventPublisher != null) {
            eventPublisher.runUpdated(run.correlationId());
        }
        PipelineRun.Counters updatedCounters = new PipelineRun.Counters(
                expectedItems, newParsed, responded, accepted);
        return new PipelineRun(
                run.correlationId(),
                run.entity(),
                run.source(),
                run.chunks(),
                updatedCounters,
                nextStatus,
                run.uploadedAt(),
                run.dispatchedAt(),
                now,
                completedAt);
    }

    private boolean isPricesEntity(String entity) {
        return "prices".equalsIgnoreCase(entity) || "productPrice".equalsIgnoreCase(entity);
    }

    private boolean allExpectedChunksReceived(PipelineRun run) {
        if (run.chunks() == null || run.chunks().isEmpty()) {
            return true;
        }
        int maxDeclared = 0;
        for (PipelineRun.Chunk chunk : run.chunks()) {
            if (chunk != null && chunk.totalChunkCount() != null && chunk.totalChunkCount() > maxDeclared) {
                maxDeclared = chunk.totalChunkCount();
            }
        }
        if (maxDeclared <= 0) {
            return true;
        }
        return run.chunks().size() >= maxDeclared;
    }

    private boolean gracePeriodElapsed(PipelineRun run) {
        Instant ref = run.dispatchedAt() != null
                ? run.dispatchedAt()
                : (run.lastEventAt() != null ? run.lastEventAt() : run.uploadedAt());
        if (ref == null) {
            return false;
        }
        long elapsedMs = Duration.between(ref, Instant.now()).toMillis();
        return elapsedMs >= pricesProperties.getNoChangesGraceMs();
    }
}
