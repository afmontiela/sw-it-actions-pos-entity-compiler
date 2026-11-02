package org.poscompiler.liverflow.shared.persistence;

import java.util.Optional;

import org.bson.types.ObjectId;
import org.poscompiler.liverflow.shared.persistence.model.PipelineEvent;
import org.poscompiler.liverflow.shared.persistence.model.PipelineStage;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Spring Data repository for {@link PipelineEvent}. The core persistence path goes
 * through {@code MongoTemplate.findAndModify(... upsert=true)} in
 * {@link PipelineEventWriter} to keep the dedup atomic; this repository only
 * exposes read-only finders used by {@link PipelineRunService} to join events
 * across stages (e.g. look up the matching {@code gcsUpload} event when an
 * {@code orchestrator-exrates} event arrives).
 */
public interface PipelineEventRepository extends MongoRepository<PipelineEvent, ObjectId> {

    Optional<PipelineEvent> findByListenerAndMessageId(String listener, String messageId);

    Optional<PipelineEvent> findByStageAndMessageId(PipelineStage stage, String messageId);
}
