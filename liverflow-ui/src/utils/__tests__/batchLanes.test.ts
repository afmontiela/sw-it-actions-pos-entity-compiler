import { describe, expect, it } from "vitest";
import type { PipelineItemResponse, PipelineRunResponse } from "@/api/types";
import { deriveBatchLanes } from "../batchLanes";
import { latestBatchAcks } from "../batchAck";

function makeRun(
  overrides: Partial<PipelineRunResponse> = {},
): PipelineRunResponse {
  return {
    correlationId: "cid-batches",
    entity: "prices",
    source: null,
    chunks: [],
    counters: {
      expectedItems: 0,
      parsed: 0,
      responded: 0,
      accepted: 0,
    },
    status: "IN_PROGRESS",
    uploadedAt: null,
    dispatchedAt: null,
    lastEventAt: null,
    completedAt: null,
    ...overrides,
  };
}

function item(fileName: string, status: PipelineItemResponse["status"]): PipelineItemResponse {
  return {
    fileName,
    correlationId: "cid-batches",
    entity: "prices",
    parsed:
      status === "PARSED_PENDING"
        ? null
        : {
            messageId: `msg-${fileName}`,
            moduleName: "prices",
            publishedAt: "2026-11-11T12:00:00Z",
            data: null,
            eventId: null,
          },
    responses:
      status === "ACCEPTED"
        ? [
            {
              messageId: `ack-${fileName}`,
              publishedAt: "2026-11-11T12:05:00Z",
              acceptedCount: 1,
              eventId: null,
            },
          ]
        : status === "REJECTED"
          ? [
              {
                messageId: `nack-${fileName}`,
                publishedAt: "2026-11-11T12:05:00Z",
                acceptedCount: 0,
                eventId: null,
              },
            ]
          : [],
    responseCount: status === "ACCEPTED" || status === "REJECTED" ? 1 : 0,
    status,
    updatedAt: null,
  };
}

describe("deriveBatchLanes", () => {
  it("no bifurca con cero o un lote", () => {
    expect(deriveBatchLanes(makeRun(), [])).toBeNull();
    expect(deriveBatchLanes(makeRun(), [item("solo.xml", "PARSED")])).toBeNull();
  });

  it("ordena por chunk y traduce el estado de cada lote", () => {
    const model = deriveBatchLanes(
      makeRun({
        workerPersistence: {
          stateCollection: null,
          batchesCollection: null,
          recordsEvaluated: 2,
          recordsInserted: 2,
          recordsUpdated: 0,
          recordsUnchanged: 0,
          recordsDbError: 0,
          recordsToEmit: 2,
          batchesSaved: 2,
          completedChunks: 2,
          batches: [
            {
              chunkIndex: 1,
              batchSeq: 0,
              batchKey: "b1",
              fileName: "lote-1.xml",
              recordCount: 1,
            },
            {
              chunkIndex: 0,
              batchSeq: 0,
              batchKey: "b0",
              fileName: "lote-0.xml",
              recordCount: 1,
            },
          ],
          eventIds: null,
        },
      }),
      [item("lote-0.xml", "ACCEPTED"), item("lote-1.xml", "REJECTED")],
    );

    expect(model?.lanes.map((lane) => lane.fileName)).toEqual(["lote-0.xml", "lote-1.xml"]);
    expect(model?.lanes[0]).toMatchObject({
      request: "completed",
      response: "completed",
      requestLabel: "Enviado",
      responseLabel: "Aceptado",
    });
    expect(model?.lanes[1]?.response).toBe("error");
    expect(model?.summary).toBeNull();
  });

  it("resume los lotes que pasan del tope", () => {
    const batches = Array.from({ length: 14 }, (_, index) => ({
      chunkIndex: 0,
      batchSeq: index,
      batchKey: `b${index}`,
      fileName: `lote-${index}.xml`,
      recordCount: 1,
    }));
    const model = deriveBatchLanes(
      makeRun({
        workerPersistence: {
          stateCollection: null,
          batchesCollection: null,
          recordsEvaluated: 10,
          recordsInserted: 10,
          recordsUpdated: 0,
          recordsUnchanged: 0,
          recordsDbError: 0,
          recordsToEmit: 10,
          batchesSaved: 10,
          completedChunks: 1,
          batches,
          eventIds: null,
        },
      }),
      batches.map((batch) => item(batch.fileName!, "PARSED")),
    );

    expect(model?.lanes).toHaveLength(12);
    expect(model?.summary).toMatchObject({
      hiddenCount: 2,
      label: "+2 lotes",
      request: "completed",
      response: "active",
    });
  });

  it("junta el lote guardado con su respuesta aunque el nombre no coincida tal cual", () => {
    const model = deriveBatchLanes(
      makeRun({
        workerPersistence: {
          stateCollection: null,
          batchesCollection: null,
          recordsEvaluated: 2,
          recordsInserted: 2,
          recordsUpdated: 0,
          recordsUnchanged: 0,
          recordsDbError: 0,
          recordsToEmit: 2,
          batchesSaved: 2,
          completedChunks: 2,
          batches: [
            {
              chunkIndex: 8,
              batchSeq: 0,
              batchKey: "opaque-8",
              fileName: null,
              recordCount: 1,
            },
            {
              chunkIndex: 9,
              batchSeq: 0,
              batchKey: "opaque-9",
              fileName: null,
              recordCount: 1,
            },
          ],
          eventIds: null,
        },
      }),
      [item("price-batch-8-0.xml", "PARSED"), item("price-batch-9-0.xml", "PARSED")],
      latestBatchAcks([
        {
          fileName: "price-batch-0-0.xml",
          payloadRaw: JSON.stringify({
            fileName: "price-batch-9-0.xml",
            status: "OK",
            statusCode: 200,
            responseBody: "imported",
          }),
          publishTime: "2026-11-11T14:16:04Z",
        },
        {
          fileName: "price-batch-8-0.xml",
          payloadRaw: JSON.stringify({
            fileName: "price-batch-8-0.xml",
            status: "ERROR",
            statusCode: 500,
            responseBody: "An error occured when trying to import the file.",
          }),
          publishTime: "2026-11-11T14:16:04Z",
        },
      ]),
    );

    expect(model?.lanes).toHaveLength(2);
    expect(model?.lanes[0]).toMatchObject({
      fileName: "price-batch-8-0.xml",
      response: "error",
      responseLabel: "Rechazado",
    });
    expect(model?.lanes[1]).toMatchObject({
      fileName: "price-batch-9-0.xml",
      response: "completed",
      responseLabel: "Aceptado",
    });
  });
});
