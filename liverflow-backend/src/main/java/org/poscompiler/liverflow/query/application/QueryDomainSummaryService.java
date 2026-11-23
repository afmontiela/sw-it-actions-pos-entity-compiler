package org.poscompiler.liverflow.query.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.poscompiler.liverflow.query.core.port.in.QueryDomainSummariesUseCase;
import org.poscompiler.liverflow.shared.core.model.DomainDefinition;
import org.poscompiler.liverflow.shared.core.model.DomainRunCounters;
import org.poscompiler.liverflow.shared.core.model.DomainSummary;
import org.poscompiler.liverflow.shared.core.model.EntityStatusCount;
import org.poscompiler.liverflow.shared.core.model.PipelineRunStatus;
import org.poscompiler.liverflow.shared.core.port.out.PipelineRunRepositoryPort;
import org.springframework.stereotype.Service;

/**
 * Application service that implements {@link QueryDomainSummariesUseCase}. Associates
 * each {@link EntityStatusCount} bucket from {@link PipelineRunRepositoryPort#countRunsByEntityAndStatus()}
 * with a configured {@link DomainDefinition} (case-insensitive entity match with fallback
 * to the domain marked {@code defaultDomain = true}) and aggregates run counts into the
 * three dashboard buckets:
 * <ul>
 *   <li>{@code inProgress}: {@code UPLOADED}, {@code DISPATCHED}, {@code IN_PROGRESS}</li>
 *   <li>{@code completed}: {@code COMPLETED}</li>
 *   <li>{@code failed}: {@code PARTIAL}, {@code STALLED}, {@code CONTROL_MISMATCH}</li>
 * </ul>
 */
@Service
public class QueryDomainSummaryService implements QueryDomainSummariesUseCase {

    private final List<DomainDefinition> domains;
    private final PipelineRunRepositoryPort runRepository;

    public QueryDomainSummaryService(List<DomainDefinition> domains,
                                     PipelineRunRepositoryPort runRepository) {
        Objects.requireNonNull(domains, "domains must not be null");
        this.domains = List.copyOf(domains);
        this.runRepository = Objects.requireNonNull(runRepository, "runRepository must not be null");
    }

    @Override
    public List<DomainSummary> listDomainSummaries() {
        if (domains.isEmpty()) {
            return List.of();
        }

        Map<String, MutableCounters> countersByDomain = new LinkedHashMap<>();
        for (DomainDefinition domain : domains) {
            countersByDomain.put(domain.id(), new MutableCounters());
        }

        List<EntityStatusCount> rawCounts = runRepository.countRunsByEntityAndStatus();
        if (rawCounts != null) {
            for (EntityStatusCount bucket : rawCounts) {
                if (bucket == null || bucket.status() == null || bucket.count() <= 0) {
                    continue;
                }
                String targetDomainId = resolveDomainId(bucket.entity());
                if (targetDomainId == null) {
                    continue;
                }
                MutableCounters accumulator = countersByDomain.get(targetDomainId);
                if (accumulator != null) {
                    accumulator.add(bucket.status(), bucket.count());
                }
            }
        }

        return domains.stream()
                .map(domain -> new DomainSummary(
                        domain.id(),
                        domain.name(),
                        domain.description(),
                        domain.entities(),
                        domain.endpoints(),
                        countersByDomain.get(domain.id()).toRecord()))
                .toList();
    }

    String resolveDomainId(String entity) {
        if (entity != null && !entity.isBlank()) {
            String normalized = entity.trim().toLowerCase(Locale.ROOT);
            for (DomainDefinition domain : domains) {
                for (String configuredEntity : domain.entities()) {
                    if (configuredEntity != null
                            && configuredEntity.trim().toLowerCase(Locale.ROOT).equals(normalized)) {
                        return domain.id();
                    }
                }
            }
        }
        for (DomainDefinition domain : domains) {
            if (domain.defaultDomain()) {
                return domain.id();
            }
        }
        return domains.getFirst().id();
    }

    private static final class MutableCounters {
        private long inProgress;
        private long completed;
        private long failed;

        void add(PipelineRunStatus status, long count) {
            switch (status) {
                case UPLOADED, DISPATCHED, IN_PROGRESS -> inProgress += count;
                case COMPLETED -> completed += count;
                case PARTIAL, STALLED, CONTROL_MISMATCH -> failed += count;
            }
        }

        DomainRunCounters toRecord() {
            long total = inProgress + completed + failed;
            return new DomainRunCounters(inProgress, completed, failed, total);
        }
    }
}
