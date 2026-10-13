package org.poscompiler.monitor.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.poscompiler.monitor.persistence.model.PipelineEvent;
import org.poscompiler.monitor.persistence.model.PipelineItem;
import org.poscompiler.monitor.persistence.model.PipelineRun;
import org.poscompiler.monitor.persistence.model.PipelineStage;
import org.poscompiler.monitor.rest.dto.PipelineEventResponse;
import org.poscompiler.monitor.rest.dto.PipelineItemResponse;
import org.poscompiler.monitor.rest.dto.PipelineRunResponse;
import org.poscompiler.monitor.rest.mapper.PipelineEventMapper;
import org.poscompiler.monitor.rest.mapper.PipelineItemMapper;
import org.poscompiler.monitor.rest.mapper.PipelineRunMapper;

/**
 * Pure unit coverage of the three static mappers. No Spring context — mappers are
 * side-effect-free pure functions; a {@code @SpringBootTest} would be overkill.
 */
class PipelineMappersTest {

    @Test
    void mapsFullPipelineRun() {
        PipelineRun run = new PipelineRun();
        run.setCorrelationId("cid-123");
        run.setEntity("exrates");
        run.setStatus(PipelineRun.Status.COMPLETED);
        run.setUploadedAt(Instant.parse("2026-10-13T10:00:00Z"));
        run.setDispatchedAt(Instant.parse("2026-10-13T10:00:10Z"));
        run.setLastEventAt(Instant.parse("2026-10-13T10:05:00Z"));
        run.setCompletedAt(Instant.parse("2026-10-13T10:05:00Z"));

        PipelineRun.Source source = new PipelineRun.Source();
        source.setBucket("my-bucket");
        source.setObjectId("exrates/tdc.dat.txt");
        source.setGeneration("1");
        source.setGcsMessageId("gcs-msg-1");
        source.setSize(1024L);
        source.setMd5Hash("abc123");
        run.setSource(source);

        PipelineRun.Chunk chunk = new PipelineRun.Chunk();
        chunk.setChunkIndex(0);
        chunk.setTotalChunkCount(1);
        chunk.setStartLine(1);
        chunk.setEndLine(5);
        chunk.setFilePath("gs://my-bucket/exrates/tdc.dat.txt");
        chunk.setMessageId("orch-msg-1");
        run.setChunks(List.of(chunk));

        PipelineRun.Counters counters = new PipelineRun.Counters();
        counters.setExpectedItems(5);
        counters.setParsed(5);
        counters.setResponded(5);
        counters.setAccepted(5);
        run.setCounters(counters);

        PipelineRunResponse response = PipelineRunMapper.toResponse(run);

        assertEquals("cid-123", response.correlationId());
        assertEquals("exrates", response.entity());
        assertEquals("COMPLETED", response.status());
        assertEquals(Instant.parse("2026-10-13T10:05:00Z"), response.lastEventAt());
        assertNotNull(response.source());
        assertEquals("my-bucket", response.source().bucket());
        assertEquals(1024L, response.source().size());
        assertEquals(1, response.chunks().size());
        assertEquals(5, response.counters().accepted());
    }

    @Test
    void mapsPipelineRunWithNullSourceAndEmptyChunks() {
        PipelineRun run = new PipelineRun();
        run.setCorrelationId("cid-empty");

        PipelineRunResponse response = PipelineRunMapper.toResponse(run);

        assertEquals("cid-empty", response.correlationId());
        assertNull(response.source());
        assertTrue(response.chunks().isEmpty());
        assertNotNull(response.counters());
    }

    @Test
    void mapsFullPipelineItem() {
        PipelineItem item = new PipelineItem();
        item.setFileName("exchangeRate-abc.xml");
        item.setCorrelationId("cid-1");
        item.setEntity("exrates");
        item.setStatus(PipelineItem.Status.ACCEPTED);
        item.setResponseCount(1);
        item.setUpdatedAt(Instant.parse("2026-10-13T10:05:00Z"));

        PipelineItem.Parsed parsed = new PipelineItem.Parsed();
        parsed.setMessageId("parse-msg-1");
        parsed.setModuleName("exrates");
        parsed.setPublishedAt(Instant.parse("2026-10-13T10:04:00Z"));
        parsed.setData(Map.of("fromCurrencyId", "USD", "toCurrencyId", "MXN"));
        item.setParsed(parsed);

        PipelineItem.Response resp = new PipelineItem.Response();
        resp.setMessageId("resp-msg-1");
        resp.setPublishedAt(Instant.parse("2026-10-13T10:04:30Z"));
        resp.setAcceptedCount(1);
        item.setResponses(List.of(resp));

        PipelineItemResponse response = PipelineItemMapper.toResponse(item);

        assertEquals("exchangeRate-abc.xml", response.fileName());
        assertEquals("ACCEPTED", response.status());
        assertEquals(1, response.responses().size());
        assertEquals("USD", response.parsed().data().get("fromCurrencyId"));
    }

    @Test
    void mapsFullPipelineEventWithHexId() {
        ObjectId oid = new ObjectId();
        PipelineEvent event = new PipelineEvent();
        event.setId(oid);
        event.setListener("gcs-upload");
        event.setStage(PipelineStage.GCS_UPLOAD);
        event.setMessageId("gcs-msg-1");
        event.setCorrelationId(null);
        event.setPayloadRaw("{\"bucket\":\"b\"}");
        event.setPublishTime(Instant.parse("2026-10-13T10:00:00Z"));
        event.setReceivedAt(Instant.parse("2026-10-13T10:00:00.100Z"));
        event.setAttributes(Map.of("eventType", "OBJECT_FINALIZE"));

        PipelineEventResponse response = PipelineEventMapper.toResponse(event);

        assertEquals(oid.toHexString(), response.id());
        assertEquals(24, response.id().length());
        assertEquals("GCS_UPLOAD", response.stage());
        assertEquals("gcs-upload", response.listener());
        assertEquals("{\"bucket\":\"b\"}", response.payloadRaw());
    }

    @Test
    void mapsPipelineEventWithHexFallbackPayload() {
        PipelineEvent event = new PipelineEvent();
        event.setId(new ObjectId());
        event.setListener("worker-messaging-request");
        event.setStage(PipelineStage.WORKER_MESSAGING_REQUEST);
        event.setMessageId("m-1");
        event.setPayloadRaw("0xdeadbeef");

        PipelineEventResponse response = PipelineEventMapper.toResponse(event);

        assertEquals("0xdeadbeef", response.payloadRaw(),
                "Hex-fallback payloads must round-trip unchanged");
    }
}
