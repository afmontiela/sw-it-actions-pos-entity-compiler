package org.poscompiler.liverflow.shared.persistence;

import org.poscompiler.liverflow.shared.persistence.model.PipelineItem;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Spring Data repository for {@link PipelineItem}. Analogous role to
 * {@link PipelineRunRepository} — the write path uses {@code MongoTemplate}
 * directly inside {@link PipelineRunService} so operations stay atomic. The REST
 * layer uses findById for detail lookups and goes through {@code MongoTemplate}
 * for filtered/paginated reads (combined status + correlationId filters composed
 * from optional request params).
 */
public interface PipelineItemRepository extends MongoRepository<PipelineItem, String> {
}
