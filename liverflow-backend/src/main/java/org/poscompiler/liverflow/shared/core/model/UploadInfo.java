package org.poscompiler.liverflow.shared.core.model;

import java.time.Instant;

/**
 * Core (domain) bundle of everything the adapter extracts from a matching {@code GCS_UPLOAD}
 * event when joining it from an {@code ORCHESTRATOR} event. Populated by the adapter
 * (parsing + Mongo lookup live in infra per design D9); the projection consumes it as an
 * {@code Optional} slot of {@link
 * org.poscompiler.liverflow.ingestion.core.service.PipelineProjectionContext}.
 *
 * <p>All fields except {@link #eventId} are nullable: a matched upload with an unparseable
 * JSON payload (or a payload missing {@code size} / {@code md5Hash}) still yields a bundle
 * with those slots as {@code null}. An empty {@code Optional<UploadInfo>} means "no
 * matching upload event found at all" (the reordering branch where the orchestrator came
 * before the upload).
 *
 * @param eventId      24-char hex id of the {@code pipelineEvents} entry for the matching
 *                     {@code GCS_UPLOAD} event. Required when the bundle is present; the
 *                     adapter is the only producer and always has it from the Mongo
 *                     findBy.
 * @param publishTime  {@code publishTime} of the matched upload event — populates
 *                     {@code PipelineRun.uploadedAt} (the pre-refactor service used this
 *                     exact field).
 * @param size         {@code size} key extracted from the upload JSON; {@code null} if the
 *                     payload is unparseable or lacks the key.
 * @param md5Hash      {@code md5Hash} key extracted from the upload JSON; same contract.
 * @param gcsMessageId {@code messageId} of the matched {@code GCS_UPLOAD} event (useful
 *                     when the orchestrator event did not carry {@code x-gcs-message-id}
 *                     in its attributes and was joined by bucket + objectId).
 * @param generation   {@code objectGeneration} from the matched {@code GCS_UPLOAD} event.
 */
public record UploadInfo(
        String eventId,
        Instant publishTime,
        Long size,
        String md5Hash,
        String gcsMessageId,
        String generation) {

    public UploadInfo(String eventId, Instant publishTime, Long size, String md5Hash) {
        this(eventId, publishTime, size, md5Hash, null, null);
    }
}
