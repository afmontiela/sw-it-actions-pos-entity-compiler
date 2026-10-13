package org.poscompiler.monitor.persistence;

import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Spring Data repository for {@link PipelineItem}. Analogous role to
 * {@link PipelineRunRepository} — the write path uses {@code MongoTemplate}
 * directly inside {@link PipelineRunService} so operations stay atomic.
 */
public interface PipelineItemRepository extends MongoRepository<PipelineItem, String> {
}
