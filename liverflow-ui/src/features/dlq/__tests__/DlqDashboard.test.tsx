import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router-dom";
import { describe, expect, it } from "vitest";
import type { PipelineEventResponse } from "@/api/types";
import {
  DlqEventsTable,
  filterDlqEventsByRepublishStatus,
  getDeadLetterDeliveryCount,
  getDeadLetterSourceSubscription,
  isDlqEventRepublished,
} from "../DlqDashboard";

const pendingDlqEvent: PipelineEventResponse = {
  id: "654ab1234567890abcdef001",
  listener: "orchestrator-prices-dlq",
  stage: "DLQ",
  messageId: "msg-dlq-001",
  correlationId: "corr-prices-123",
  fileName: null,
  moduleName: null,
  attributes: {
    CloudPubSubDeadLetterSourceDeliveryCount: "5",
    CloudPubSubDeadLetterSourceSubscription:
      "serviciosretail.orchestrate-prices.sub.add.v1.dev.monitor1",
  },
  payloadRaw: '{"correlationId":"corr-prices-123"}',
  publishTime: "2026-04-20T12:00:00Z",
  receivedAt: "2026-04-20T12:00:01Z",
  republishedAt: null,
  republishedMessageId: null,
  republishCount: 0,
};

const republishedDlqEvent: PipelineEventResponse = {
  ...pendingDlqEvent,
  id: "654ab1234567890abcdef002",
  messageId: "msg-dlq-002",
  correlationId: "corr-prices-456",
  republishedAt: "2026-04-20T12:15:00Z",
  republishedMessageId: "pub-msg-999",
  republishCount: 2,
};

describe("DlqDashboard helpers", () => {
  it("identifies pending vs republished DLQ events", () => {
    expect(isDlqEventRepublished(pendingDlqEvent)).toBe(false);
    expect(isDlqEventRepublished(republishedDlqEvent)).toBe(true);
  });

  it("filters DLQ events by republish status (ALL, PENDING, REPUBLISHED)", () => {
    const items = [pendingDlqEvent, republishedDlqEvent];
    expect(filterDlqEventsByRepublishStatus(items, "ALL")).toHaveLength(2);
    expect(filterDlqEventsByRepublishStatus(items, "PENDING")).toEqual([
      pendingDlqEvent,
    ]);
    expect(filterDlqEventsByRepublishStatus(items, "REPUBLISHED")).toEqual([
      republishedDlqEvent,
    ]);
  });

  it("extracts CloudPubSubDeadLetter* attributes with safe fallbacks", () => {
    expect(getDeadLetterDeliveryCount(pendingDlqEvent.attributes)).toBe("5");
    expect(getDeadLetterDeliveryCount({})).toBe("—");
    expect(getDeadLetterSourceSubscription(pendingDlqEvent.attributes)).toBe(
      "serviciosretail.orchestrate-prices.sub.add.v1.dev.monitor1",
    );
    expect(getDeadLetterSourceSubscription(undefined)).toBe("—");
  });
});

describe("DlqEventsTable", () => {
  it("renders DLQ events with delivery count, source subscription, republish status badges, and action buttons", () => {
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <DlqEventsTable rows={[pendingDlqEvent, republishedDlqEvent]} />
      </MemoryRouter>,
    );

    expect(html).toContain("orchestrator-prices-dlq");
    expect(html).toContain("/monitoring/runs/corr-prices-123");
    expect(html).toContain("5 intentos");
    expect(html).toContain(
      "serviciosretail.orchestrate-prices.sub.add.v1.dev.monitor1",
    );
    expect(html).toContain("Pendiente");
    expect(html).toContain("Reenviado (2)");
    expect(html).toContain("Reenviar");
    expect(html).toContain("Volver a reenviar");
    expect(html).toContain("/monitoring/events/654ab1234567890abcdef001");
  });

  it("renders empty state when there are no DLQ events", () => {
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <DlqEventsTable rows={[]} />
      </MemoryRouter>,
    );

    expect(html).toContain("Sin mensajes en Dead-Letter Queue");
  });
});
