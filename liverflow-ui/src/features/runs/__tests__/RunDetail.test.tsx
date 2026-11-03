import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { PipelineRunResponse } from "@/api/types";
import {
  RunItemsEmptyState,
  isNoChangesCompletedRun,
} from "@/features/runs/RunDetail";

function makeRun(
  overrides: Partial<PipelineRunResponse> = {},
): PipelineRunResponse {
  return {
    correlationId: "corr-prices-0",
    entity: "prices",
    source: {
      bucket: "bucket",
      objectId: "prices/dups.dat",
      generation: null,
      gcsMessageId: "gcs-msg-1",
      size: 288,
      md5Hash: null,
      uploadEventId: null,
      orchestratorEventId: null,
    },
    chunks: [
      {
        chunkIndex: 0,
        totalChunkCount: 1,
        startLine: 1,
        endLine: 5,
        filePath: "gs://bucket/prices/dups.dat",
        messageId: "msg-orch-1",
      },
    ],
    counters: {
      expectedItems: 5,
      parsed: 0,
      responded: 0,
      accepted: 0,
    },
    status: "COMPLETED",
    uploadedAt: "2026-11-03T03:00:00Z",
    dispatchedAt: "2026-11-03T03:00:01Z",
    lastEventAt: "2026-11-03T03:00:01Z",
    completedAt: "2026-11-03T03:00:16Z",
    ...overrides,
  };
}

describe("RunDetail no-change batch runs notice", () => {
  it("isNoChangesCompletedRun retorna true cuando el run está COMPLETED con parsed === 0 y responded === 0", () => {
    expect(isNoChangesCompletedRun(makeRun())).toBe(true);
    expect(
      isNoChangesCompletedRun(
        makeRun({
          status: "DISPATCHED",
          completedAt: null,
        }),
      ),
    ).toBe(false);
    expect(
      isNoChangesCompletedRun(
        makeRun({
          counters: { expectedItems: 5, parsed: 1, responded: 1, accepted: 5 },
        }),
      ),
    ).toBe(false);
  });

  it("RunItemsEmptyState muestra aviso de 0 lotes emitidos (precios sin cambios en BD) cuando el run completó sin lotes", () => {
    const html = renderToStaticMarkup(<RunItemsEmptyState run={makeRun()} />);
    expect(html).toContain("0 lotes emitidos (precios sin cambios en BD)");
    expect(html).toContain("duplicados en la base de datos");
    expect(html).toContain("Estate Manager");
  });

  it("RunItemsEmptyState muestra 'Sin items todavía' cuando el run sigue en curso", () => {
    const html = renderToStaticMarkup(
      <RunItemsEmptyState
        run={makeRun({ status: "DISPATCHED", completedAt: null })}
      />,
    );
    expect(html).toContain("Sin items todavía");
    expect(html).toContain(
      "El worker-parser aún no ha publicado XMLs para este run.",
    );
  });
});
