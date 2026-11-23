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
  it("marca las 6 stages como completed cuando el run está COMPLETED", () => {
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
    expect(s.parserTelemetry.state).toBe("completed");
    expect(s.workerPersistence.state).toBe("completed");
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
    expect(s.parserTelemetry.state).toBe("pending");
    expect(s.workerPersistence.state).toBe("pending");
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

  it("marca parser como completed y response como skipped cuando un run legacy de prices completa con 0 lotes (duplicados/sin cambios)", () => {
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

  it("marca orchestrator en error y etapas posteriores en skipped cuando status === CONTROL_MISMATCH", () => {
    const run = makeRun({
      entity: "prices",
      status: "CONTROL_MISMATCH",
      control: {
        headerRaw: "[1000]",
        expectedRecords: 1000,
        physicalRecords: 998,
        matches: false,
        discrepancy: -2,
        status: "ABORTED_CONTROL_MISMATCH",
        totalChunkCount: 0,
        eventId: "ev-control-1",
      },
    });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("completed");
    expect(s.orchestrator.state).toBe("error");
    expect(s.orchestrator.progressLabel).toContain("998 / 1000");
    expect(s.parserTelemetry.state).toBe("skipped");
    expect(s.workerPersistence.state).toBe("skipped");
    expect(s.parser.state).toBe("skipped");
    expect(s.response.state).toBe("skipped");
  });

  it("muestra BigQuery View como origen cuando source.type === BIGQUERY_VIEW", () => {
    const run = makeRun({
      entity: "commercialhierarchy",
      status: "DISPATCHED",
      dispatchedAt: "2026-11-06T10:00:00Z",
      source: {
        type: "BIGQUERY_VIEW",
        uri: "bq://proj.dataset.vw_hier",
        bucket: null,
        objectId: null,
        generation: null,
        gcsMessageId: null,
        size: null,
        md5Hash: null,
        bigQuery: {
          projectId: "proj",
          dataset: "dataset",
          viewName: "vw_hier",
          jobId: "job-1",
          queryTimestamp: "2026-11-06T09:59:00Z",
          filterCriteria: "2026-11-06",
        },
        uploadEventId: null,
        orchestratorEventId: "ev-orch-1",
      },
    });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("completed");
    expect(s.gcs.label).toBe("BigQuery View");
    expect(s.gcs.progressLabel).toBe("vw_hier");
  });

  it("refleja parserTelemetry y workerPersistence con 0 lotes y N sin cambios marcando parser y response como skipped", () => {
    const run = makeRun({
      entity: "prices",
      status: "COMPLETED",
      dispatchedAt: "2026-11-06T10:00:00Z",
      completedAt: "2026-11-06T10:00:05Z",
      parserTelemetry: {
        completedChunks: 1,
        recordsRead: 5,
        recordsValidFormat: 5,
        recordsInvalidFormat: 0,
        recordsFilteredOut: 0,
        errorsSample: [],
        eventIds: ["ev-pt-1"],
      },
      workerPersistence: {
        completedChunks: 1,
        stateCollection: "prices",
        batchesCollection: "priceBatches",
        recordsEvaluated: 5,
        recordsInserted: 0,
        recordsUpdated: 0,
        recordsUnchanged: 5,
        recordsDbError: 0,
        recordsToEmit: 0,
        batchesSaved: 0,
        batches: [],
        eventIds: ["ev-wp-1"],
      },
      counters: {
        expectedItems: 5,
        parsed: 0,
        responded: 0,
        accepted: 0,
      },
    });
    const s = computeStageStatus(run);
    expect(s.parserTelemetry.state).toBe("completed");
    expect(s.parserTelemetry.progressLabel).toBe("5 válidos");
    expect(s.workerPersistence.state).toBe("completed");
    expect(s.workerPersistence.progressLabel).toBe("0 lotes · 5 sin cambios");
    expect(s.parser.state).toBe("skipped");
    expect(s.response.state).toBe("skipped");
  });

  it("marca parserTelemetry en error y etapas posteriores en skipped cuando 100% de los registros son inválidos (sin activar Worker — Parser simultáneamente)", () => {
    const run = makeRun({
      entity: "prices",
      status: "IN_PROGRESS",
      dispatchedAt: "2026-11-10T09:00:00Z",
      chunks: [
        {
          chunkIndex: 6,
          totalChunkCount: 8,
          startLine: 6001,
          endLine: 7000,
          filePath: "gs://bucket/prices/invalid.dat",
          messageId: "msg-ch-6",
        },
      ],
      parserTelemetry: {
        completedChunks: 1,
        recordsRead: 0,
        recordsValidFormat: 0,
        recordsInvalidFormat: 0,
        recordsFilteredOut: 0,
        errorsSample: Array.from({ length: 50 }, (_, idx) => ({
          chunkIndex: 6,
          line: 6001 + idx,
          recordKey: `BAD-${idx}`,
          errorCode: "INVALID_COLUMN_COUNT",
          message: "Expected 11 columns",
        })),
        eventIds: ["ev-pt-6"],
      },
      counters: {
        expectedItems: 7500,
        parsed: 0,
        responded: 0,
        accepted: 0,
      },
    });
    const s = computeStageStatus(run);
    expect(s.gcs.state).toBe("completed");
    expect(s.orchestrator.state).toBe("completed");
    expect(s.parserTelemetry.state).toBe("error");
    expect(s.parserTelemetry.progressLabel).toBe(
      "0 válidos · ≥50 inválidos · 1/8 chunks",
    );
    expect(s.workerPersistence.state).toBe("skipped");
    expect(s.workerPersistence.progressLabel).toBe("sin registros válidos");
    expect(s.parser.state).toBe("skipped");
    expect(s.parser.progressLabel).toBe("0 lotes (formato inválido)");
    expect(s.response.state).toBe("skipped");
  });

  it("no activa Worker — Parser mientras Parser Telemetry está en progreso y Worker Persistence está pendiente", () => {
    const run = makeRun({
      entity: "prices",
      status: "DISPATCHED",
      dispatchedAt: "2026-11-10T09:00:00Z",
      chunks: [
        {
          chunkIndex: 0,
          totalChunkCount: 2,
          startLine: 1,
          endLine: 1000,
          filePath: "gs://bucket/prices/valid.dat",
          messageId: "msg-ch-0",
        },
      ],
      counters: {
        expectedItems: 1000,
        parsed: 0,
        responded: 0,
        accepted: 0,
      },
    });
    const s = computeStageStatus(run);
    expect(s.orchestrator.state).toBe("completed");
    expect(s.parserTelemetry.state).toBe("active");
    expect(s.workerPersistence.state).toBe("pending");
    expect(s.parser.state).toBe("pending");
    expect(s.response.state).toBe("pending");
  });
});
