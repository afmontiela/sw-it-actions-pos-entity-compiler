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
});
