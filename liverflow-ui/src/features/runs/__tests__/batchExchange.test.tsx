import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import type { PipelineItemResponse } from "@/api/types";
import {
  BatchExchangeMark,
  describeBatchExchange,
} from "@/features/runs/batchExchange";

function item(
  overrides: Partial<PipelineItemResponse> = {},
): PipelineItemResponse {
  return {
    fileName: "price-batch-0-0.xml",
    correlationId: "corr-1",
    entity: "prices",
    parsed: null,
    responses: [],
    responseCount: 0,
    status: "PARSED",
    updatedAt: null,
    ...overrides,
  };
}

describe("describeBatchExchange", () => {
  it("marca el request enviado y la respuesta aceptada, con sus horas", () => {
    const exchange = describeBatchExchange(
      item({
        status: "ACCEPTED",
        parsed: {
          messageId: "req-1",
          moduleName: "prices",
          publishedAt: "2026-11-11T14:00:00Z",
          data: null,
          eventId: "ev-req",
        },
        responses: [
          {
            messageId: "res-1",
            publishedAt: "2026-11-11T14:05:00Z",
            acceptedCount: 12,
            eventId: "ev-res",
          },
        ],
        responseCount: 1,
      }),
    );

    expect(exchange.requestLabel).toBe("Enviado");
    expect(exchange.requestAt).toBe("2026-11-11T14:00:00Z");
    expect(exchange.responseLabel).toBe("Aceptado");
    expect(exchange.responseAt).toBe("2026-11-11T14:05:00Z");
    expect(exchange.acceptedCount).toBe(12);
  });

  it("deja el request pendiente y la respuesta en espera cuando el lote todavía no sale", () => {
    const exchange = describeBatchExchange(item({ status: "PARSED" }));
    expect(exchange.requestLabel).toBe("Pendiente");
    expect(exchange.responseLabel).toBe("Sin respuesta");
  });

  it("marca esperando cuando el request ya salió y no hay respuesta", () => {
    const exchange = describeBatchExchange(
      item({
        status: "PARSED",
        parsed: {
          messageId: "req-2",
          moduleName: "prices",
          publishedAt: "2026-11-11T15:00:00Z",
          data: null,
          eventId: null,
        },
      }),
    );
    expect(exchange.requestLabel).toBe("Enviado");
    expect(exchange.responseLabel).toBe("Esperando");
    expect(exchange.responseAt).toBeNull();
  });

  it("marca rechazado cuando la respuesta llega con cero aceptados", () => {
    const exchange = describeBatchExchange(
      item({
        status: "REJECTED",
        parsed: {
          messageId: "req-3",
          moduleName: "prices",
          publishedAt: "2026-11-11T16:00:00Z",
          data: null,
          eventId: null,
        },
        responses: [
          {
            messageId: "res-3",
            publishedAt: "2026-11-11T16:02:00Z",
            acceptedCount: 0,
            eventId: null,
          },
        ],
        responseCount: 1,
      }),
    );
    expect(exchange.responseLabel).toBe("Rechazado");
    expect(exchange.responseAt).toBe("2026-11-11T16:02:00Z");
  });

  it("pinta la hora junto a Enviado y Aceptado", () => {
    const html = renderToStaticMarkup(
      <BatchExchangeMark label="Aceptado" at="2026-11-11T14:05:00Z" detail="12 aceptados" />,
    );
    expect(html).toContain("Aceptado");
    expect(html).toContain("12 aceptados");
    expect(html).toContain("2026-11-11");
  });
});
