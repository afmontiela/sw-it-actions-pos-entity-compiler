import { describe, expect, it } from "vitest";
import { computeStageStatus } from "@/utils/computeStageStatus";
import type { PipelineRunResponse } from "@/api/types";

function makeRun(overrides: Partial<PipelineRunResponse> = {}): PipelineRunResponse {
  return {
    correlationId: "cid-test",
    entity: "exrates",
    source: {
      bucket: "bucket",
      objectId: "obj",
      generation: null,
      gcsMessageId: "gcs-msg-1",
      size: null,
      md5Hash: null,
      uploadEventId: null,
      orchestratorEventId: null,
    },
    chunks: [],
    counters: {
      expectedItems: null,
      parsed: null,
      responded: null,
      accepted: null,
    },
    status: "UPLOADED",
    uploadedAt: "2026-10-13T00:00:00Z",
    dispatchedAt: null,
    lastEventAt: "2026-10-13T00:00:00Z",
    completedAt: null,
    ...overrides,
  };
}

describe("computeStageStatus", () => {
  it("marca las 4 stages como completed cuando el run está COMPLETED", () => {
    const run = makeRun({
      status: "COMPLETED",
      dispatchedAt: "2026-10-13T00:01:00Z",
      completedAt: "2026-10-13T00:05:00Z",
      counters: {
        expectedItems: 5,
        parsed: 5,
        responded: 5,
        accepted: 5,
      },
    });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("completed");
    expect(s.orchestrator.state).toBe("completed");
    expect(s.parser.state).toBe("completed");
    expect(s.response.state).toBe("completed");
  });

  it("marca parser como completed y muestra lotes + líneas para runs por batch (prices) cuando parsed < expectedItems", () => {
    const run = makeRun({
      entity: "prices",
      status: "COMPLETED",
      dispatchedAt: "2026-11-02T18:45:45Z",
      completedAt: "2026-11-03T02:45:27Z",
      chunks: [
        {
          chunkIndex: 0,
          totalChunkCount: 1,
          startLine: 1,
          endLine: 5,
          filePath: "gs://crp-dev-sis-posbcs-bkt01/prices/precios_skus_test_11campos_v2_delta.dat",
          messageId: "22192992583147935",
        },
      ],
      counters: {
        expectedItems: 5,
        parsed: 1,
        responded: 1,
        accepted: 10,
      },
    });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("completed");
    expect(s.orchestrator.state).toBe("completed");
    expect(s.parser.state).toBe("completed");
    expect(s.parser.progressLabel).toBe("1 lote · 5 líneas");
    expect(s.response.state).toBe("completed");
    expect(s.response.progressLabel).toBe("1 resp · 10 ok");
  });

  it("marca parser como active cuando IN_PROGRESS con parsed < expectedItems", () => {
    const run = makeRun({
      status: "IN_PROGRESS",
      dispatchedAt: "2026-10-13T00:01:00Z",
      counters: {
        expectedItems: 5,
        parsed: 2,
        responded: 1,
        accepted: 1,
      },
    });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("completed");
    expect(s.orchestrator.state).toBe("completed");
    expect(s.parser.state).toBe("active");
    expect(s.parser.progressLabel).toBe("2 / 5");
    expect(s.response.state).toBe("active");
  });

  it("marca stages como error cuando STALLED con parsed > 0", () => {
    const run = makeRun({
      status: "STALLED",
      dispatchedAt: "2026-10-13T00:01:00Z",
      counters: {
        expectedItems: 5,
        parsed: 2,
        responded: 0,
        accepted: 0,
      },
    });
    const s = computeStageStatus(run);
    expect(s.parser.state).toBe("error");
    expect(s.response.state).toBe("error");
  });

  it("marca sólo gcs como completed cuando UPLOADED sin dispatchedAt", () => {
    const run = makeRun({ status: "UPLOADED", dispatchedAt: null });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("completed");
    expect(s.orchestrator.state).toBe("active");
    expect(s.parser.state).toBe("pending");
    expect(s.response.state).toBe("pending");
  });

  it("marca gcs como pending si no hay source.gcsMessageId (reordering)", () => {
    const run = makeRun({
      source: {
        bucket: null,
        objectId: null,
        generation: null,
        gcsMessageId: null,
        size: null,
        md5Hash: null,
        uploadEventId: null,
        orchestratorEventId: null,
      },
      status: "DISPATCHED",
      dispatchedAt: "2026-10-13T00:01:00Z",
    });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("pending");
    expect(s.orchestrator.state).toBe("completed");
  });

  it("marca parser como completed y response como skipped cuando un run de prices completa con 0 lotes (duplicados/sin cambios)", () => {
    const run = makeRun({
      entity: "prices",
      status: "COMPLETED",
      dispatchedAt: "2026-11-03T03:00:00Z",
      completedAt: "2026-11-03T03:00:16Z",
      chunks: [
        {
          chunkIndex: 0,
          totalChunkCount: 1,
          startLine: 1,
          endLine: 5,
          filePath: "gs://bucket/prices/dups.dat",
          messageId: "msg-1",
        },
      ],
      counters: {
        expectedItems: 5,
        parsed: 0,
        responded: 0,
        accepted: 0,
      },
    });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("completed");
    expect(s.orchestrator.state).toBe("completed");
    expect(s.parser.state).toBe("completed");
    expect(s.parser.progressLabel).toBe("0 lotes · 5 líneas (sin cambios)");
    expect(s.response.state).toBe("skipped");
    expect(s.response.progressLabel).toBe("sin envío (duplicados)");
  });

  it("muestra progreso por lotes para runs de prices en progreso esperando respuesta", () => {
    const run = makeRun({
      entity: "prices",
      status: "IN_PROGRESS",
      dispatchedAt: "2026-11-03T03:00:00Z",
      chunks: [
        {
          chunkIndex: 0,
          totalChunkCount: 1,
          startLine: 1,
          endLine: 5,
          filePath: "gs://bucket/prices/delta.dat",
          messageId: "msg-1",
        },
      ],
      counters: {
        expectedItems: 5,
        parsed: 2,
        responded: 1,
        accepted: 10,
      },
    });
    const s = computeStageStatus(run);
    expect(s.parser.state).toBe("completed");
    expect(s.parser.progressLabel).toBe("2 lotes · 5 líneas");
    expect(s.response.state).toBe("active");
    expect(s.response.progressLabel).toBe("1 resp · 10 ok");
  });
});
