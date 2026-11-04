import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router-dom";
import { describe, expect, it } from "vitest";
import type { PipelineEventResponse, PipelineRunResponse } from "@/api/types";
import {
  RunDlqAlertBanner,
  RunDlqSection,
  RunItemsEmptyState,
  buildRunKpis,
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
      dlq: 0,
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
          counters: {
            expectedItems: 5,
            parsed: 1,
            responded: 1,
            accepted: 5,
            dlq: 0,
          },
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

describe("RunDetail DLQ KPI, alert banner, and DLQ section", () => {
  it("buildRunKpis incluye el KPI 'Mensajes en DLQ' con tono danger cuando counters.dlq > 0", () => {
    const cleanKpis = buildRunKpis(makeRun());
    const dlqTileClean = cleanKpis.find((k) => k.label === "Mensajes en DLQ");
    expect(dlqTileClean).toBeDefined();
    expect(dlqTileClean?.value).toBe("0");
    expect(dlqTileClean?.tone).toBe("default");

    const dlqKpis = buildRunKpis(
      makeRun({
        counters: {
          expectedItems: 5,
          parsed: 0,
          responded: 0,
          accepted: 0,
          dlq: 2,
        },
      }),
    );
    const dlqTileAlert = dlqKpis.find((k) => k.label === "Mensajes en DLQ");
    expect(dlqTileAlert?.value).toBe("2");
    expect(dlqTileAlert?.tone).toBe("danger");
  });

  it("RunDlqAlertBanner sólo se renderiza cuando dlqCount > 0", () => {
    const emptyHtml = renderToStaticMarkup(
      <MemoryRouter>
        <RunDlqAlertBanner dlqCount={0} />
      </MemoryRouter>,
    );
    expect(emptyHtml).toBe("");

    const alertHtml = renderToStaticMarkup(
      <MemoryRouter>
        <RunDlqAlertBanner dlqCount={1} />
      </MemoryRouter>,
    );
    expect(alertHtml).toContain("Dead-Letter Queue (DLQ)");
    expect(alertHtml).toContain("/monitoring/dlq");
  });

  it("RunDlqSection muestra los eventos DLQ del run con acción 'Reenviar al tópico principal'", () => {
    const dlqEvent: PipelineEventResponse = {
      id: "654ab1234567890abcdef099",
      listener: "orchestrator-prices-dlq",
      stage: "DLQ",
      messageId: "msg-dlq-run-1",
      correlationId: "corr-prices-0",
      fileName: null,
      moduleName: null,
      attributes: {
        CloudPubSubDeadLetterSourceDeliveryCount: "5",
      },
      payloadRaw: '{"correlationId":"corr-prices-0"}',
      publishTime: "2026-11-03T03:00:05Z",
      receivedAt: "2026-11-03T03:00:06Z",
      republishedAt: null,
      republishedMessageId: null,
      republishCount: 0,
    };

    const html = renderToStaticMarkup(
      <MemoryRouter>
        <RunDlqSection dlqCount={1} events={[dlqEvent]} />
      </MemoryRouter>,
    );

    expect(html).toContain("Mensajes en Dead-Letter Queue (DLQ)");
    expect(html).toContain("msg-dlq-run-1");
    expect(html).toContain("5 intentos");
    expect(html).toContain("Reenviar al tópico principal");
    expect(html).toContain("/monitoring/events/654ab1234567890abcdef099");
  });
});
