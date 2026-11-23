import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter } from "react-router-dom";
import { describe, expect, it } from "vitest";
import { LISTENER_NAMES, PIPELINE_STAGES, type PipelineEventResponse } from "@/api/types";
import { DlqEventDiagnosticsCard, languageForStage } from "../EventDetail";
import { EventsTable } from "../EventsTable";

const dlqEvent: PipelineEventResponse = {
  id: "654ab1234567890abcdef010",
  listener: "orchestrator-prices-dlq",
  stage: "DLQ",
  messageId: "msg-dlq-detail-1",
  correlationId: "corr-dlq-detail-1",
  fileName: null,
  moduleName: null,
  attributes: {
    CloudPubSubDeadLetterSourceDeliveryCount: "5",
    CloudPubSubDeadLetterSourceSubscription:
      "serviciosretail.orchestrate-prices.sub.add.v1.dev.monitor1",
    CloudPubSubDeadLetterSourceSubscriptionProject: "crp-dev-sis-posbcs",
    CloudPubSubDeadLetterSourceTopicPublishTime: "2026-04-20T11:55:00Z",
  },
  payloadRaw: '{"correlationId":"corr-dlq-detail-1"}',
  publishTime: "2026-04-20T12:00:00Z",
  receivedAt: "2026-04-20T12:00:01Z",
  republishedAt: "2026-04-20T12:10:00Z",
  republishedMessageId: "repub-msg-777",
  republishCount: 1,
};

describe("DLQ integration in EventsExplorer & EventDetail", () => {
  it("PIPELINE_STAGES y LISTENER_NAMES incluyen DLQ y los 3 nuevos stages de telemetría/control", () => {
    expect(PIPELINE_STAGES).toContain("DLQ");
    expect(PIPELINE_STAGES).toContain("ORCHESTRATOR_CONTROL");
    expect(PIPELINE_STAGES).toContain("PARSER_TELEMETRY");
    expect(PIPELINE_STAGES).toContain("WORKER_PERSISTENCE");
    expect(LISTENER_NAMES).toContain("orchestrator-prices-dlq");
    expect(LISTENER_NAMES).toContain("orchestrator-control");
    expect(LISTENER_NAMES).toContain("worker-parser-telemetry");
    expect(LISTENER_NAMES).toContain("worker-persistence");
    expect(languageForStage("DLQ")).toBe("json");
    expect(languageForStage("ORCHESTRATOR_CONTROL")).toBe("json");
    expect(languageForStage("PARSER_TELEMETRY")).toBe("json");
    expect(languageForStage("WORKER_PERSISTENCE")).toBe("json");
  });

  it("EventsTable renderiza stage DLQ con badge danger y link a detalle", () => {
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <EventsTable rows={[dlqEvent]} />
      </MemoryRouter>,
    );

    expect(html).toContain("orchestrator-prices-dlq");
    expect(html).toContain("DLQ");
    expect(html).toContain("/monitoring/events/654ab1234567890abcdef010");
  });

  it("DlqEventDiagnosticsCard muestra los atributos CloudPubSubDeadLetter*, auditoría de reenvío y acción de republicar", () => {
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <DlqEventDiagnosticsCard event={dlqEvent} />
      </MemoryRouter>,
    );

    expect(html).toContain("Diagnóstico Dead-Letter Queue (DLQ)");
    expect(html).toContain("5 intentos fallidos");
    expect(html).toContain(
      "serviciosretail.orchestrate-prices.sub.add.v1.dev.monitor1",
    );
    expect(html).toContain("crp-dev-sis-posbcs");
    expect(html).toContain("repub-msg-777");
    expect(html).toContain("Reenviado (1)");
    expect(html).toContain("Volver a reenviar al tópico principal");
  });

  it("DlqEventDiagnosticsCard no se renderiza cuando stage !== DLQ", () => {
    const nonDlqEvent: PipelineEventResponse = {
      ...dlqEvent,
      stage: "ORCHESTRATOR",
    };
    const html = renderToStaticMarkup(
      <MemoryRouter>
        <DlqEventDiagnosticsCard event={nonDlqEvent} />
      </MemoryRouter>,
    );
    expect(html).toBe("");
  });
});
