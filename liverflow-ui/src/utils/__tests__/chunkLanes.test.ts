import { describe, expect, it } from "vitest";
import type { PipelineRunResponse } from "@/api/types";
import { deriveChunkLanes } from "../chunkLanes";

function makeRun(
  overrides: Partial<PipelineRunResponse> = {},
): PipelineRunResponse {
  return {
    correlationId: "cid-lanes",
    entity: "prices",
    source: null,
    chunks: [],
    counters: {
      expectedItems: 0,
      parsed: 0,
      responded: 0,
      accepted: 0,
    },
    status: "UPLOADED",
    uploadedAt: null,
    dispatchedAt: null,
    lastEventAt: null,
    completedAt: null,
    ...overrides,
  };
}

describe("deriveChunkLanes", () => {
  it("no bifurca con un chunk, sin total, o con aborto de control", () => {
    expect(deriveChunkLanes(makeRun())).toBeNull();
    expect(
      deriveChunkLanes(
        makeRun({
          control: {
            headerRaw: null,
            expectedRecords: 1,
            physicalRecords: 1,
            matches: true,
            discrepancy: 0,
            status: "DISPATCHED",
            totalChunkCount: 1,
            eventId: null,
          },
          chunks: [
            {
              chunkIndex: 0,
              totalChunkCount: 1,
              startLine: 1,
              endLine: 10,
              filePath: null,
              messageId: null,
            },
          ],
        }),
      ),
    ).toBeNull();
    expect(
      deriveChunkLanes(
        makeRun({
          status: "CONTROL_MISMATCH",
          control: {
            headerRaw: "[9]",
            expectedRecords: 9,
            physicalRecords: 8,
            matches: false,
            discrepancy: 1,
            status: "ABORTED_CONTROL_MISMATCH",
            totalChunkCount: 0,
            eventId: null,
          },
        }),
      ),
    ).toBeNull();
  });

  it("conserva el rango de líneas de dos chunks", () => {
    const model = deriveChunkLanes(
      makeRun({
        control: {
          headerRaw: null,
          expectedRecords: 1000,
          physicalRecords: 1000,
          matches: true,
          discrepancy: 0,
          status: "DISPATCHED",
          totalChunkCount: 2,
          eventId: null,
        },
        chunks: [
          {
            chunkIndex: 0,
            totalChunkCount: 2,
            startLine: 1,
            endLine: 500,
            filePath: null,
            messageId: null,
          },
          {
            chunkIndex: 1,
            totalChunkCount: 2,
            startLine: 501,
            endLine: 1000,
            filePath: null,
            messageId: null,
          },
        ],
      }),
    );

    expect(model?.lanes.map((lane) => lane.chunkIndex)).toEqual([0, 1]);
    expect(model?.lanes[0]).toMatchObject({ startLine: 1, endLine: 500 });
    expect(model?.lanes[1]).toMatchObject({ startLine: 501, endLine: 1000 });
    expect(model?.summary).toBeNull();
  });

  it("marca telemetría en error por errorsSample y persistencia solo en los índices procesados", () => {
    const model = deriveChunkLanes(
      makeRun({
        control: {
          headerRaw: null,
          expectedRecords: 1000,
          physicalRecords: 1000,
          matches: true,
          discrepancy: 0,
          status: "DISPATCHED",
          totalChunkCount: 2,
          eventId: null,
        },
        parserTelemetry: {
          recordsRead: 1000,
          recordsValidFormat: 500,
          recordsInvalidFormat: 1,
          recordsFilteredOut: 0,
          completedChunks: 1,
          processedChunkIndices: [0],
          errorsSample: [
            {
              chunkIndex: 1,
              line: 10,
              recordKey: null,
              errorCode: "FORMAT",
              message: "bad",
            },
          ],
          eventIds: [],
        },
        workerPersistence: {
          stateCollection: null,
          batchesCollection: null,
          recordsEvaluated: 500,
          recordsInserted: 1,
          recordsUpdated: 0,
          recordsUnchanged: 0,
          recordsDbError: 0,
          recordsToEmit: 1,
          batchesSaved: 1,
          completedChunks: 1,
          processedChunkIndices: [0],
          batches: [],
          eventIds: [],
        },
      }),
    );

    expect(model?.lanes[0]?.telemetry).toBe("completed");
    expect(model?.lanes[1]?.telemetry).toBe("error");
    expect(model?.lanes[0]?.persistence).toBe("completed");
    expect(model?.lanes[1]?.persistence).not.toBe("completed");
  });

  it("resume a partir del sexto índice", () => {
    const model = deriveChunkLanes(
      makeRun({
        control: {
          headerRaw: null,
          expectedRecords: 10,
          physicalRecords: 10,
          matches: true,
          discrepancy: 0,
          status: "DISPATCHED",
          totalChunkCount: 10,
          eventId: null,
        },
      }),
    );

    expect(model?.lanes).toHaveLength(6);
    expect(model?.lanes.map((lane) => lane.chunkIndex)).toEqual([0, 1, 2, 3, 4, 5]);
    expect(model?.summary).toMatchObject({
      hiddenCount: 4,
      label: "+4 chunks",
    });
  });

  it("completa todos los pasos cuando completedChunks cubre el total y no hay índices", () => {
    const model = deriveChunkLanes(
      makeRun({
        control: {
          headerRaw: null,
          expectedRecords: 2,
          physicalRecords: 2,
          matches: true,
          discrepancy: 0,
          status: "DISPATCHED",
          totalChunkCount: 2,
          eventId: null,
        },
        parserTelemetry: {
          recordsRead: 2,
          recordsValidFormat: 2,
          recordsInvalidFormat: 0,
          recordsFilteredOut: 0,
          completedChunks: 2,
          errorsSample: [],
          eventIds: [],
        },
        workerPersistence: {
          stateCollection: null,
          batchesCollection: null,
          recordsEvaluated: 2,
          recordsInserted: 2,
          recordsUpdated: 0,
          recordsUnchanged: 0,
          recordsDbError: 0,
          recordsToEmit: 2,
          batchesSaved: 1,
          completedChunks: 2,
          batches: [],
          eventIds: [],
        },
      }),
    );

    expect(model?.lanes).toEqual([
      expect.objectContaining({
        chunkIndex: 0,
        telemetry: "completed",
        persistence: "completed",
      }),
      expect.objectContaining({
        chunkIndex: 1,
        telemetry: "completed",
        persistence: "completed",
      }),
    ]);
  });

  it("abre tres carriles pendientes cuando el total está declarado y los chunks no llegaron", () => {
    const model = deriveChunkLanes(
      makeRun({
        control: {
          headerRaw: null,
          expectedRecords: 3,
          physicalRecords: 3,
          matches: true,
          discrepancy: 0,
          status: null,
          totalChunkCount: 3,
          eventId: null,
        },
        chunks: [],
      }),
    );

    expect(model?.lanes).toHaveLength(3);
    expect(model?.lanes.map((lane) => lane.telemetry)).toEqual([
      "pending",
      "pending",
      "pending",
    ]);
    expect(model?.lanes.map((lane) => lane.persistence)).toEqual([
      "pending",
      "pending",
      "pending",
    ]);
  });
});
