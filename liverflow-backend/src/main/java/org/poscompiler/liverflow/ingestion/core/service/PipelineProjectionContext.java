package org.poscompiler.liverflow.ingestion.core.service;

import java.util.Optional;

import org.poscompiler.liverflow.shared.core.model.ParsedXmlData;
import org.poscompiler.liverflow.shared.core.model.PipelineItem;
import org.poscompiler.liverflow.shared.core.model.PipelineRun;
import org.poscompiler.liverflow.shared.core.model.ResponseAck;
import org.poscompiler.liverflow.shared.core.model.UploadInfo;

/**
 * Read-only context the adapter pre-loads for the projection. Design D3.
 *
 * <p>Every slot is an {@link Optional} because each stage uses a different subset:
 * <ul>
 *   <li>{@code GCS_UPLOAD} uses none — purely event-driven.</li>
 *   <li>{@code ORCHESTRATOR} uses {@link #uploadInfo} (parsed from the joined
 *       {@code GCS_UPLOAD} event), {@link #orchestratorChunk} (parsed from the
 *       orchestrator payload), and optionally {@link #currentRun} (for multi-chunk runs).</li>
 *   <li>{@code WORKER_MESSAGING_REQUEST} uses {@link #currentItem} (pre-read via
 *       {@code findById} to detect {@code PARSED_PENDING}) and {@link #parsedXml}.</li>
 *   <li>{@code WORKER_MESSAGING_RESPONSE} uses {@link #responseAck}.</li>
 * </ul>
 *
 * <p>The projection never contacts Mongo nor parses raw payloads itself — those are
 * adapter responsibilities (design D9). The context is the single boundary where the
 * adapter hands over pre-digested domain data.
 */
public record PipelineProjectionContext(
        Optional<PipelineItem> currentItem,
        Optional<UploadInfo> uploadInfo,
        Optional<ParsedXmlData> parsedXml,
        Optional<ResponseAck> responseAck,
        Optional<PipelineRun.Chunk> orchestratorChunk,
        Optional<PipelineRun> currentRun) {

    /**
     * Backwards-compatible 5-argument constructor for callers that do not supply
     * {@code currentRun}.
     */
    public PipelineProjectionContext(
            Optional<PipelineItem> currentItem,
            Optional<UploadInfo> uploadInfo,
            Optional<ParsedXmlData> parsedXml,
            Optional<ResponseAck> responseAck,
            Optional<PipelineRun.Chunk> orchestratorChunk) {
        this(currentItem, uploadInfo, parsedXml, responseAck, orchestratorChunk, Optional.empty());
    }

    /**
     * Compact canonical constructor — normalises {@code null} slots to {@link
     * Optional#empty()}. Simplifies adapter call-sites (they can pass {@code null}
     * directly instead of wrapping every argument).
     */
    public PipelineProjectionContext {
        if (currentItem == null) {
            currentItem = Optional.empty();
        }
        if (uploadInfo == null) {
            uploadInfo = Optional.empty();
        }
        if (parsedXml == null) {
            parsedXml = Optional.empty();
        }
        if (responseAck == null) {
            responseAck = Optional.empty();
        }
        if (orchestratorChunk == null) {
            orchestratorChunk = Optional.empty();
        }
        if (currentRun == null) {
            currentRun = Optional.empty();
        }
    }

    /** Convenience factory for stages that need no context (e.g. {@code GCS_UPLOAD}). */
    public static PipelineProjectionContext empty() {
        return new PipelineProjectionContext(
                Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
    }
}
