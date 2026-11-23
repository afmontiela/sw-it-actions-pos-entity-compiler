import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { buildPipelineGraph, fittedCanvasHeight } from "../PipelineDiagram";
import { externalEdgeStroke } from "../ExternalEndpointNode";
import { computeStageStatus } from "@/utils/computeStageStatus";
import type { PipelineRunResponse, PipelineRunChunk } from "@/api/types";

function makeRun(
  overrides: Partial<PipelineRunResponse> = {},
): PipelineRunResponse {
  return {
    correlationId: "cid-diagram",
    entity: "prices",
    source: {
      type: "SAP_GCS_FILE",
      uri: "gs://bucket/prices/file.dat",
      bucket: "bucket",
      objectId: "prices/file.dat",
      generation: "1",
      gcsMessageId: "gcs-1",
      size: 512,
      md5Hash: null,
      uploadEventId: "ev-gcs",
      orchestratorEventId: "ev-orch",
    },
    chunks: [],
    counters: {
      expectedItems: 10,
      parsed: 1,
      responded: 1,
      accepted: 10,
    },
    status: "COMPLETED",
    uploadedAt: "2026-11-06T10:00:00Z",
    dispatchedAt: "2026-11-06T10:00:01Z",
    lastEventAt: "2026-11-06T10:00:05Z",
    completedAt: "2026-11-06T10:00:05Z",
    ...overrides,
  };
}

function chunk(
  chunkIndex: number,
  totalChunkCount: number,
  startLine: number,
  endLine: number,
): PipelineRunChunk {
  return {
    chunkIndex,
    totalChunkCount,
    startLine,
    endLine,
    filePath: null,
    messageId: null,
  };
}

function control(totalChunkCount: number) {
  return {
    headerRaw: null,
    expectedRecords: totalChunkCount,
    physicalRecords: totalChunkCount,
    matches: true,
    discrepancy: 0,
    status: "DISPATCHED",
    totalChunkCount,
    eventId: null,
  };
}

describe("buildPipelineGraph", () => {
  it("encierra telemetría y persistencia en Worker Parser y el request en Worker Messaging", () => {
    const run = makeRun();
    const stages = computeStageStatus(run);
    const { nodes, edges, height } = buildPipelineGraph(stages, [], false, run);

    const ids = nodes.map((node) => node.id);
    expect(ids.indexOf("worker-parser")).toBeLessThan(ids.indexOf("parserTelemetry"));
    expect(ids.indexOf("worker-parser")).toBeLessThan(ids.indexOf("workerPersistence"));
    expect(ids.indexOf("worker-messaging")).toBeLessThan(ids.indexOf("parser"));
    expect(ids.indexOf("worker-messaging")).toBeLessThan(ids.indexOf("response"));

    const parserFrame = nodes.find((node) => node.id === "worker-parser");
    const messagingFrame = nodes.find((node) => node.id === "worker-messaging");
    expect(parserFrame?.data).toMatchObject({
      title: "Worker Parser",
      description: expect.stringMatching(/bloques/i),
    });
    expect(messagingFrame?.data).toMatchObject({
      title: "Worker Messaging",
      description: expect.stringMatching(/Estate Manager/),
    });
    expect(parserFrame?.style?.width).toEqual(expect.any(Number));
    expect(parserFrame?.style?.height).toEqual(expect.any(Number));
    expect(messagingFrame?.style?.width).toEqual(expect.any(Number));
    expect(messagingFrame?.style?.height).toEqual(expect.any(Number));

    expect(nodes.find((node) => node.id === "parserTelemetry")?.parentNode).toBe(
      "worker-parser",
    );
    expect(nodes.find((node) => node.id === "workerPersistence")?.parentNode).toBe(
      "worker-parser",
    );
    expect(nodes.find((node) => node.id === "parser")?.parentNode).toBe(
      "worker-messaging",
    );
    expect(nodes.find((node) => node.id === "parser")?.data).toMatchObject({
      label: "Request XML",
      hint: expect.stringMatching(/Estate Manager/),
    });
    expect(nodes.find((node) => node.id === "gcs")?.data).toMatchObject({
      hint: expect.stringMatching(/archivo/i),
    });
    expect(nodes.find((node) => node.id === "orchestrator")?.data).toMatchObject({
      hint: expect.stringMatching(/registros/i),
    });
    expect(nodes.find((node) => node.id === "parserTelemetry")?.data).toMatchObject({
      hint: expect.stringMatching(/bien escritos/i),
    });
    expect(nodes.find((node) => node.id === "workerPersistence")?.data).toMatchObject({
      hint: expect.stringMatching(/guarda/i),
    });
    expect(nodes.find((node) => node.id === "response")?.parentNode).toBe(
      "worker-messaging",
    );
    expect(nodes.find((node) => node.id === "response")?.data).toMatchObject({
      hint: expect.stringMatching(/Estate Manager/),
    });
    expect(nodes.find((node) => node.id === "parserTelemetry")?.style).toMatchObject({
      pointerEvents: "auto",
    });

    expect(edges.map((edge) => `${edge.source}->${edge.target}`)).toEqual([
      "gcs->orchestrator",
      "orchestrator->parserTelemetry",
      "parserTelemetry->workerPersistence",
      "workerPersistence->parser",
      "parser->response",
    ]);
    expect(height).toBeGreaterThan(200);
    expect(height).toBeLessThan(320);
  });

  it("coloca Estate Manager entre Request XML y Response", () => {
    const up = makeRun();
    const upStages = computeStageStatus(up);
    const upGraph = buildPipelineGraph(
      upStages,
      [
        {
          name: "estate-manager",
          status: "UP",
          lastCheckedAt: "2026-11-06T10:00:00Z",
          changedAt: "2026-11-06T09:00:00Z",
        },
      ],
      false,
      up,
    );
    const external = upGraph.nodes.find((node) => node.id === "external-estate-manager");
    expect(external?.parentNode).toBe("worker-messaging");
    expect(upGraph.edges.map((edge) => `${edge.source}->${edge.target}`)).toEqual([
      "gcs->orchestrator",
      "orchestrator->parserTelemetry",
      "parserTelemetry->workerPersistence",
      "workerPersistence->parser",
      "parser->external-estate-manager",
      "external-estate-manager->response",
    ]);
    const dashed = upGraph.edges.filter((edge) =>
      edge.id.includes("external") || edge.target.startsWith("external") || edge.source.startsWith("external"),
    );
    expect(dashed).toHaveLength(2);
    for (const edge of dashed) {
      expect(edge.style?.strokeDasharray).toBe("6,4");
    }

    const waiting = makeRun({
      status: "IN_PROGRESS",
      completedAt: null,
      counters: { expectedItems: 10, parsed: 0, responded: 0, accepted: 0 },
    });
    const waitingStages = computeStageStatus(waiting);
    expect(waitingStages.response.state).toBe("pending");
    const downGraph = buildPipelineGraph(
      waitingStages,
      [
        {
          name: "estate-manager",
          status: "DOWN",
          lastCheckedAt: "2026-11-06T10:00:00Z",
          changedAt: "2026-11-06T10:00:00Z",
        },
      ],
      false,
      waiting,
    );
    const downEdge = downGraph.edges.find(
      (edge) => edge.source === "external-estate-manager" && edge.target === "response",
    );
    expect(downEdge?.style?.stroke).toBe(externalEdgeStroke("DOWN"));
    expect(downGraph.nodes.find((node) => node.id === "response")?.data).toMatchObject({
      blockedBy: ["Estate Manager"],
    });

    const doneGraph = buildPipelineGraph(
      upStages,
      [
        {
          name: "estate-manager",
          status: "DOWN",
          lastCheckedAt: "2026-11-06T10:00:00Z",
          changedAt: "2026-11-06T10:00:00Z",
        },
      ],
      false,
      up,
    );
    expect(doneGraph.nodes.find((node) => node.id === "response")?.data).toMatchObject({
      blockedBy: [],
    });

    const empty = buildPipelineGraph(upStages, [], false, up);
    expect(empty.nodes.some((node) => node.id.startsWith("external-"))).toBe(false);
    expect(empty.edges.some((edge) => edge.source === "parser" && edge.target === "response")).toBe(
      true,
    );
  });

  it("el marco no usa un color hexadecimal", () => {
    const source = readFileSync(
      new URL("../ModuleFrame.tsx", import.meta.url),
      "utf8",
    );
    expect(source).not.toMatch(/#[0-9A-Fa-f]{3,8}\b/);
  });

  it("usa label e icono de BigQuery cuando el origen es BIGQUERY_VIEW", () => {
    const run = makeRun({
      source: {
        type: "BIGQUERY_VIEW",
        uri: "bq://p.d.vw",
        bucket: null,
        objectId: null,
        generation: null,
        gcsMessageId: null,
        size: null,
        md5Hash: null,
        bigQuery: {
          projectId: "p",
          dataset: "d",
          viewName: "vw_prices",
          jobId: "job-1",
          queryTimestamp: "2026-11-06T10:00:00Z",
          filterCriteria: null,
        },
        uploadEventId: null,
        orchestratorEventId: "ev-orch",
      },
    });
    const { nodes } = buildPipelineGraph(computeStageStatus(run), [], false, run);
    expect(nodes.find((node) => node.id === "gcs")?.data).toMatchObject({
      label: "BigQuery View",
      sub: "bigquery",
      icon: "🔍",
    });
  });

  it("bifurca dos chunks dentro de Worker Parser y los reúne en un Request XML", () => {
    const run = makeRun({
      control: control(2),
      chunks: [chunk(0, 2, 1, 500), chunk(1, 2, 501, 1000)],
    });
    const { nodes, edges } = buildPipelineGraph(computeStageStatus(run), [], false, run);

    const telemetry = [0, 1].map((index) =>
      nodes.find((node) => node.id === `chunk-${index}-telemetry`),
    );
    expect(telemetry[0]?.data).toMatchObject({
      sub: "chunk 0",
      metrics: { progressLabel: "líneas 1–500" },
    });
    expect(telemetry[1]?.data).toMatchObject({
      sub: "chunk 1",
      metrics: { progressLabel: "líneas 501–1000" },
    });
    expect(telemetry[0]?.position.y).toBeLessThan(telemetry[1]!.position.y!);
    expect(telemetry[0]?.parentNode).toBe("worker-parser");
    expect(nodes.filter((node) => node.id === "parser")).toHaveLength(1);
    expect(
      edges.filter((edge) => edge.target === "parser").map((edge) => edge.source),
    ).toEqual(["chunk-0-persistence", "chunk-1-persistence"]);
    expect(
      nodes
        .filter((node) => node.parentNode === "worker-messaging")
        .map((node) => node.id),
    ).toEqual(["parser", "response"]);
  });

  it("muestra seis carriles y un resumen de cuatro cuando hay diez chunks", () => {
    const run = makeRun({
      control: control(10),
      chunks: Array.from({ length: 10 }, (_, index) =>
        chunk(index, 10, index * 100 + 1, (index + 1) * 100),
      ),
    });
    const { nodes } = buildPipelineGraph(computeStageStatus(run), [], false, run);
    const lanes = nodes.filter((node) => /-telemetry$/.test(node.id));
    expect(lanes).toHaveLength(6);
    const summary = nodes.find((node) => node.id === "chunk-summary");
    expect(summary?.parentNode).toBe("worker-parser");
    expect(summary?.data).toMatchObject({ label: "+4 chunks" });
    expect(
      nodes.filter((node) => node.parentNode === "worker-messaging").map((node) => node.id),
    ).toEqual(["parser", "response"]);
  });

  it("en viewport angosto apila los módulos y crece con los carriles", () => {
    const two = makeRun({
      control: control(2),
      chunks: [chunk(0, 2, 1, 500), chunk(1, 2, 501, 1000)],
    });
    const one = makeRun();
    const narrowTwo = buildPipelineGraph(computeStageStatus(two), [], true, two);
    const narrowOne = buildPipelineGraph(computeStageStatus(one), [], true, one);

    const parser = narrowTwo.nodes.find((node) => node.id === "worker-parser");
    const messaging = narrowTwo.nodes.find((node) => node.id === "worker-messaging");
    const gcs = narrowTwo.nodes.find((node) => node.id === "gcs");
    const orchestrator = narrowTwo.nodes.find((node) => node.id === "orchestrator");
    expect(gcs!.position.y).toBeLessThan(orchestrator!.position.y);
    expect(orchestrator!.position.y).toBeLessThan(parser!.position.y);
    expect(messaging!.position.y).toBeGreaterThan(parser!.position.y);

    const telemetry = narrowTwo.nodes.find((node) => node.id === "chunk-0-telemetry");
    const persistence = narrowTwo.nodes.find((node) => node.id === "chunk-0-persistence");
    expect(persistence!.position.y).toBeGreaterThan(telemetry!.position.y);
    expect(persistence!.position.x).toBe(telemetry!.position.x);

    expect(narrowTwo.height).toBeGreaterThan(narrowOne.height);
  });

  it("bifurca Worker Messaging por lote y enlaza cada request con su chunk", () => {
    const run = makeRun({
      control: control(2),
      chunks: [chunk(0, 2, 1, 500), chunk(1, 2, 501, 1000)],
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
            chunkIndex: 0,
            batchSeq: 0,
            batchKey: "b0",
            fileName: "lote-0.xml",
            recordCount: 1,
          },
          {
            chunkIndex: 1,
            batchSeq: 0,
            batchKey: "b1",
            fileName: "lote-1.xml",
            recordCount: 1,
          },
        ],
        eventIds: null,
      },
    });
    const items = [
      {
        fileName: "lote-0.xml",
        correlationId: "cid-diagram",
        entity: "prices",
        parsed: {
          messageId: "req-0",
          moduleName: "prices",
          publishedAt: "2026-11-11T12:00:00Z",
          data: null,
          eventId: null,
        },
        responses: [
          {
            messageId: "res-0",
            publishedAt: "2026-11-11T12:01:00Z",
            acceptedCount: 12,
            eventId: null,
          },
        ],
        responseCount: 1,
        status: "ACCEPTED" as const,
        updatedAt: "2026-11-11T12:01:00Z",
      },
      {
        fileName: "lote-1.xml",
        correlationId: "cid-diagram",
        entity: "prices",
        parsed: {
          messageId: "req-1",
          moduleName: "prices",
          publishedAt: "2026-11-11T12:02:00Z",
          data: null,
          eventId: null,
        },
        responses: [],
        responseCount: 0,
        status: "PARSED" as const,
        updatedAt: "2026-11-11T12:02:00Z",
      },
    ];
    const { nodes, edges } = buildPipelineGraph(
      computeStageStatus(run),
      [{ name: "estate-manager", status: "UP", lastCheckedAt: null, changedAt: null }],
      false,
      run,
      items,
    );

    expect(nodes.find((node) => node.id === "parser")).toBeUndefined();
    expect(nodes.find((node) => node.id === "batch-0-request")?.data).toMatchObject({
      label: "Request",
      metrics: { state: "completed", progressLabel: "Enviado" },
    });
    expect(nodes.find((node) => node.id === "batch-0-response")?.data).toMatchObject({
      metrics: { state: "completed", progressLabel: "Aceptado · 12" },
    });
    expect(nodes.find((node) => node.id === "batch-1-response")?.data).toMatchObject({
      metrics: { state: "active", progressLabel: "Esperando" },
    });
    expect(nodes.map((node) => node.id)).toContain("batch-0-external-estate-manager");
    const pairs = edges.map((edge) => `${edge.source}->${edge.target}`);
    expect(pairs).toEqual(
      expect.arrayContaining([
        "orchestrator->batch-0-telemetry",
        "batch-0-telemetry->batch-0-persistence",
        "batch-0-persistence->batch-0-request",
        "batch-1-persistence->batch-1-request",
        "batch-0-request->batch-0-external-estate-manager",
        "batch-0-external-estate-manager->batch-0-response",
      ]),
    );
    const outgoing = new Map<string, number>();
    for (const edge of edges) {
      outgoing.set(edge.source, (outgoing.get(edge.source) ?? 0) + 1);
    }
    for (const [source, count] of outgoing) {
      if (source !== "orchestrator") expect(count, source).toBe(1);
    }
  });

  it("ajusta el alto del lienzo al aspecto del grafo", () => {
    const run = makeRun();
    const graph = buildPipelineGraph(computeStageStatus(run), [], false, run);
    const fitted = fittedCanvasHeight(1200, graph.width, graph.height);
    expect(graph.width).toBeGreaterThan(graph.height * 3);
    expect(fitted).toBeLessThan(graph.height);
    expect(fitted).toBeGreaterThan(100);
    expect(fittedCanvasHeight(0, graph.width, graph.height)).toBe(graph.height);
  });
});
