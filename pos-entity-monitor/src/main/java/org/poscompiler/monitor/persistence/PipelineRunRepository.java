package org.poscompiler.monitor.persistence;

import org.poscompiler.monitor.persistence.model.PipelineRun;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Spring Data repository for {@link PipelineRun}. The write path uses
 * {@code MongoTemplate} inside {@link PipelineRunService} so counters can be
 * incremented atomically with {@code $inc}; this repository is used mostly for
 * tests and for the future REST layer.
 */
public interface PipelineRunRepository extends MongoRepository<PipelineRun, String> {
}
