package org.poscompiler.liverflow.shared.persistence;

import org.poscompiler.liverflow.shared.persistence.model.PipelineRun;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Spring Data repository for {@link PipelineRun}. The write path uses
 * {@code MongoTemplate} inside {@link PipelineRunService} so counters can be
 * incremented atomically with {@code $inc}; this repository is used by the REST
 * layer for simple lookups (findById, findAll). All filtered/paginated reads go
 * through {@code MongoTemplate} directly from the controllers to compose the
 * Query dynamically from optional request parameters.
 */
public interface PipelineRunRepository extends MongoRepository<PipelineRun, String> {
}
