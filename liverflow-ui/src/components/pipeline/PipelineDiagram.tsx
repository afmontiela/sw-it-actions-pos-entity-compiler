import { useEffect, useMemo, useRef, useState } from "react";
import ReactFlow, {
  Background,
  Controls,
  MarkerType,
  type Edge,
  type Node,
} from "reactflow";
import "reactflow/dist/style.css";
import { useSelector } from "react-redux";
import type { PipelineItemResponse, PipelineRunResponse } from "@/api/types";
import { deriveBatchLanes, type BatchLaneModel } from "@/utils/batchLanes";
import type { BatchAck } from "@/utils/batchAck";
import {
  chunkLaneLookup,
  deriveChunkLanes,
  type ChunkLane,
  type ChunkLaneModel,
} from "@/utils/chunkLanes";
import type { StageMetrics, StageState } from "@/utils/computeStageStatus";
import {
  ExternalEndpointNode,
  computeBlockedByDeps,
  externalEdgeStroke,
  runStillRelyingOnDeps,
  titleizeEndpointName,
  type ExternalEndpointNodeData,
} from "./ExternalEndpointNode";
import { ModuleFrame, type ModuleFrameData } from "./ModuleFrame";
import { PIPELINE_HINTS } from "./pipelineHints";
import { stageNodeTypes, type StageNodeData } from "./StageNode";
import {
  selectExternalEndpointList,
  type ExternalEndpoint,
} from "@/features/externalHealth/externalHealthSlice";
import type { PipelineStageStatuses } from "@/utils/computeStageStatus";

interface PipelineDiagramProps {
  stages: PipelineStageStatuses;
  run: PipelineRunResponse;
  items?: PipelineItemResponse[];
  responseAcks?: Map<string, BatchAck>;
}

const HORIZONTAL_SPACING = 290;
const VERTICAL_SPACING = 180;
const NODE_WIDTH = 250;
const NODE_HEIGHT = 168;
const FRAME_PAD_X = 24;
const FRAME_PAD_TOP = 52;
const FRAME_PAD_BOTTOM = 20;
const FRAME_GAP = 64;
const MAX_CANVAS_HEIGHT = 720;

const STATE_RANK: Record<StageState, number> = {
  completed: 0,
  skipped: 1,
  pending: 2,
  active: 3,
  error: 4,
};

function edgeStroke(state: StageState): string {
  switch (state) {
    case "completed":
      return "var(--color-status-success)";
    case "active":
      return "var(--color-primary)";
    case "error":
      return "var(--color-status-danger)";
    case "skipped":
      return "rgba(45, 44, 79, 0.25)";
    case "pending":
    default:
      return "rgba(45, 44, 79, 0.15)";
  }
}

function worstState(a: StageState, b: StageState): StageState {
  return STATE_RANK[a] >= STATE_RANK[b] ? a : b;
}

function lineRangeLabel(
  startLine: number | null,
  endLine: number | null,
): string | undefined {
  if (startLine == null || endLine == null) return undefined;
  return `líneas ${startLine}–${endLine}`;
}

function useIsNarrow(breakpoint = 768): boolean {
  const [narrow, setNarrow] = useState(() =>
    typeof window === "undefined" ? false : window.innerWidth < breakpoint,
  );
  useEffect(() => {
    const handler = () => setNarrow(window.innerWidth < breakpoint);
    window.addEventListener("resize", handler);
    return () => window.removeEventListener("resize", handler);
  }, [breakpoint]);
  return narrow;
}

const nodeTypes = {
  ...stageNodeTypes,
  externalEndpointNode: ExternalEndpointNode,
  moduleFrame: ModuleFrame,
};

function frameNode(
  id: string,
  data: ModuleFrameData,
  position: { x: number; y: number },
  width: number,
  height: number,
): Node<ModuleFrameData> {
  return {
    id,
    type: "moduleFrame",
    data,
    position,
    width,
    height,
    zIndex: 0,
    selectable: false,
    draggable: false,
    connectable: false,
    style: { width, height, pointerEvents: "none" },
  };
}

function childNode(
  id: string,
  type: string,
  data: StageNodeData | ExternalEndpointNodeData,
  position: { x: number; y: number },
  parentNode: string,
): Node {
  return {
    id,
    type,
    data,
    position,
    parentNode,
    zIndex: 2,
    extent: "parent",
    style: { pointerEvents: "auto" },
  };
}

interface FrameBox {
  position: { x: number; y: number };
  width: number;
  height: number;
}

function parserBox(rows: number, narrow: boolean): { width: number; height: number } {
  if (narrow) {
    return {
      width: FRAME_PAD_X * 2 + NODE_WIDTH,
      height:
        FRAME_PAD_TOP +
        Math.max(0, rows - 1) * VERTICAL_SPACING +
        NODE_HEIGHT +
        FRAME_PAD_BOTTOM,
    };
  }
  return {
    width: FRAME_PAD_X * 2 + HORIZONTAL_SPACING + NODE_WIDTH,
    height:
      FRAME_PAD_TOP +
      Math.max(0, rows - 1) * VERTICAL_SPACING +
      NODE_HEIGHT +
      FRAME_PAD_BOTTOM,
  };
}

function messagingBox(columns: number, rows: number, narrow: boolean): { width: number; height: number } {
  if (narrow) {
    return {
      width: FRAME_PAD_X * 2 + NODE_WIDTH,
      height:
        FRAME_PAD_TOP +
        Math.max(0, rows - 1) * VERTICAL_SPACING +
        NODE_HEIGHT +
        FRAME_PAD_BOTTOM,
    };
  }
  return {
    width:
      FRAME_PAD_X * 2 +
      Math.max(0, columns - 1) * HORIZONTAL_SPACING +
      NODE_WIDTH,
    height:
      FRAME_PAD_TOP +
      Math.max(0, rows - 1) * VERTICAL_SPACING +
      NODE_HEIGHT +
      FRAME_PAD_BOTTOM,
  };
}

function buildStageEdge(
  id: string,
  source: string,
  target: string,
  targetState: StageState,
): Edge {
  const stroke = edgeStroke(targetState);
  const isActive = targetState === "active";
  const isSkipped = targetState === "skipped";
  return {
    id,
    source,
    target,
    animated: isActive,
    style: {
      stroke,
      strokeWidth: isActive ? 3 : 2,
      strokeDasharray: isSkipped ? "6,4" : undefined,
      filter: isActive ? `drop-shadow(0 0 6px ${stroke})` : undefined,
    },
    markerEnd: {
      type: MarkerType.ArrowClosed,
      color: stroke,
      width: 18,
      height: 18,
    },
  };
}

function stageData(
  stages: PipelineStageStatuses,
  key: "parserTelemetry" | "workerPersistence",
  overrides: Partial<StageNodeData> & { metrics?: Partial<StageMetrics> } = {},
): StageNodeData {
  const metrics = stages[key];
  return {
    label: overrides.label ?? metrics.label ?? (key === "parserTelemetry" ? "Parser Telemetry" : "Worker Persistence"),
    sub: overrides.sub ?? metrics.sub ?? (key === "parserTelemetry" ? "validación formato" : "mongo · lotes"),
    icon: overrides.icon ?? metrics.icon ?? (key === "parserTelemetry" ? "🧪" : "💾"),
    metrics: { ...metrics, ...overrides.metrics },
    side: "both",
    hint:
      overrides.hint ??
      (key === "parserTelemetry" ? PIPELINE_HINTS.telemetry : PIPELINE_HINTS.persistence),
  };
}

function singleParserChildren(
  stages: PipelineStageStatuses,
  narrow: boolean,
): Node[] {
  const telemetryPos = { x: FRAME_PAD_X, y: FRAME_PAD_TOP };
  const persistencePos = narrow
    ? { x: FRAME_PAD_X, y: FRAME_PAD_TOP + VERTICAL_SPACING }
    : { x: FRAME_PAD_X + HORIZONTAL_SPACING, y: FRAME_PAD_TOP };
  return [
    childNode(
      "parserTelemetry",
      "stageNode",
      stageData(stages, "parserTelemetry"),
      telemetryPos,
      "worker-parser",
    ),
    childNode(
      "workerPersistence",
      "stageNode",
      stageData(stages, "workerPersistence"),
      persistencePos,
      "worker-parser",
    ),
  ];
}

function laneParserChildren(model: ChunkLaneModel, narrow: boolean): Node[] {
  const nodes: Node[] = [];
  model.lanes.forEach((lane, index) => {
    const telemetryY = narrow
      ? FRAME_PAD_TOP + index * 2 * VERTICAL_SPACING
      : FRAME_PAD_TOP + index * VERTICAL_SPACING;
    const persistencePos = narrow
      ? { x: FRAME_PAD_X, y: telemetryY + VERTICAL_SPACING }
      : { x: FRAME_PAD_X + HORIZONTAL_SPACING, y: telemetryY };
    const range = lineRangeLabel(lane.startLine, lane.endLine);
    nodes.push(
      childNode(
        `chunk-${lane.chunkIndex}-telemetry`,
        "stageNode",
        {
          label: "Parser Telemetry",
          sub: `chunk ${lane.chunkIndex}`,
          icon: "🧪",
          side: "both",
          hint: PIPELINE_HINTS.telemetry,
          metrics: { state: lane.telemetry, progressLabel: range },
        },
        { x: FRAME_PAD_X, y: telemetryY },
        "worker-parser",
      ),
      childNode(
        `chunk-${lane.chunkIndex}-persistence`,
        "stageNode",
        {
          label: "Worker Persistence",
          sub: `chunk ${lane.chunkIndex}`,
          icon: "💾",
          side: "both",
          hint: PIPELINE_HINTS.persistence,
          metrics: { state: lane.persistence, progressLabel: range },
        },
        persistencePos,
        "worker-parser",
      ),
    );
  });

  if (model.summary) {
    const row = model.lanes.length;
    const y = narrow
      ? FRAME_PAD_TOP + row * 2 * VERTICAL_SPACING
      : FRAME_PAD_TOP + row * VERTICAL_SPACING;
    nodes.push(
      childNode(
        "chunk-summary",
        "stageNode",
        {
          label: model.summary.label,
          sub: "resto",
          icon: "⋯",
          side: "both",
          hint: PIPELINE_HINTS.summary,
          metrics: {
            state: worstState(model.summary.telemetry, model.summary.persistence),
            progressLabel: `${model.summary.hiddenCount} ocultos`,
          },
        },
        { x: FRAME_PAD_X, y },
        "worker-parser",
      ),
    );
  }

  return nodes;
}

function parserRowCount(model: ChunkLaneModel | null, narrow: boolean): number {
  if (model == null) return narrow ? 2 : 1;
  const summary = model.summary ? 1 : 0;
  if (narrow) return model.lanes.length * 2 + summary;
  return model.lanes.length + summary;
}

function appendPartnerEdges(
  edges: Edge[],
  sourceId: string,
  responseId: string,
  responseState: StageState,
  externalEndpoints: ExternalEndpoint[],
  idPrefix: string,
  stillRelying: boolean,
) {
  if (externalEndpoints.length === 0) {
    edges.push(buildStageEdge(`${sourceId}-${responseId}`, sourceId, responseId, responseState));
    return;
  }
  const chain = [
    sourceId,
    ...externalEndpoints.map((ep) => `${idPrefix}external-${ep.name}`),
    responseId,
  ];
  for (let i = 0; i < chain.length - 1; i += 1) {
    const src = chain[i]!;
    const dst = chain[i + 1]!;
    const isLastToResponse = dst === responseId;
    const pivotEp = isLastToResponse
      ? externalEndpoints[externalEndpoints.length - 1]!
      : externalEndpoints[i]!;
    const isDown = pivotEp.status === "DOWN" && stillRelying;
    const isResponseActive = responseState === "active";
    let stroke: string;
    if (isDown) {
      stroke = externalEdgeStroke("DOWN");
    } else if (responseState === "skipped" || responseState === "pending") {
      stroke = edgeStroke(responseState);
    } else if (isLastToResponse) {
      stroke = edgeStroke(responseState);
    } else if (stillRelying) {
      stroke = externalEdgeStroke(pivotEp.status);
    } else {
      stroke = edgeStroke(responseState);
    }
    edges.push({
      id: `${src}-${dst}`,
      source: src,
      target: dst,
      animated: isResponseActive,
      style: {
        stroke,
        strokeWidth: isDown || isResponseActive ? 3 : 2,
        strokeDasharray: "6,4",
        filter: isDown ? `drop-shadow(0 0 6px ${stroke})` : undefined,
      },
      markerEnd: {
        type: MarkerType.ArrowClosed,
        color: stroke,
        width: 18,
        height: 18,
      },
    });
  }
}

function batchRowOrigin(row: number, columns: number, narrow: boolean): number {
  if (!narrow) return FRAME_PAD_TOP + row * VERTICAL_SPACING;
  return FRAME_PAD_TOP + row * columns * VERTICAL_SPACING;
}

function slotPosition(
  slot: number,
  rowY: number,
  narrow: boolean,
): { x: number; y: number } {
  if (narrow) {
    return { x: FRAME_PAD_X, y: rowY + slot * VERTICAL_SPACING };
  }
  return { x: FRAME_PAD_X + slot * HORIZONTAL_SPACING, y: rowY };
}

function batchParserRowCount(model: BatchLaneModel, narrow: boolean): number {
  const summary = model.summary ? 1 : 0;
  if (narrow) return model.lanes.length * 2 + summary;
  return model.lanes.length + summary;
}

function batchParserChildren(
  model: BatchLaneModel,
  stages: PipelineStageStatuses,
  chunks: Map<number, ChunkLane>,
  narrow: boolean,
): Node[] {
  const nodes: Node[] = [];
  model.lanes.forEach((lane, row) => {
    const chunk = lane.chunkIndex == null ? undefined : chunks.get(lane.chunkIndex);
    const telemetryY = batchRowOrigin(row, 2, narrow);
    const range = lineRangeLabel(chunk?.startLine ?? null, chunk?.endLine ?? null);
    const chunkLabel = lane.chunkIndex != null ? `chunk ${lane.chunkIndex}` : lane.fileName;
    nodes.push(
      childNode(
        `batch-${row}-telemetry`,
        "stageNode",
        {
          label: "Parser Telemetry",
          sub: chunkLabel,
          icon: "🧪",
          side: "both",
          hint: PIPELINE_HINTS.telemetry,
          metrics: {
            state: chunk?.telemetry ?? stages.parserTelemetry.state,
            progressLabel: range ?? lane.fileName,
          },
        },
        { x: FRAME_PAD_X, y: telemetryY },
        "worker-parser",
      ),
      childNode(
        `batch-${row}-persistence`,
        "stageNode",
        {
          label: "Worker Persistence",
          sub: lane.fileName,
          icon: "💾",
          side: "both",
          hint: PIPELINE_HINTS.persistence,
          metrics: {
            state: chunk?.persistence ?? stages.workerPersistence.state,
            progressLabel: lane.batchSeq != null ? `lote ${lane.batchSeq}` : lane.fileName,
          },
        },
        narrow
          ? { x: FRAME_PAD_X, y: telemetryY + VERTICAL_SPACING }
          : { x: FRAME_PAD_X + HORIZONTAL_SPACING, y: telemetryY },
        "worker-parser",
      ),
    );
  });

  if (model.summary) {
    const row = model.lanes.length;
    nodes.push(
      childNode(
        "batch-summary-parser",
        "stageNode",
        {
          label: model.summary.label,
          sub: "resto",
          icon: "⋯",
          side: "both",
          hint: PIPELINE_HINTS.summary,
          metrics: {
            state: worstState(model.summary.request, model.summary.response),
            progressLabel: `${model.summary.hiddenCount} ocultos`,
          },
        },
        { x: FRAME_PAD_X, y: batchRowOrigin(row, 2, narrow) },
        "worker-parser",
      ),
    );
  }
  return nodes;
}

function singleMessagingNodes(
  stages: PipelineStageStatuses,
  externalEndpoints: ExternalEndpoint[],
  blockedByDeps: string[],
  narrow: boolean,
): Node[] {
  const nodes: Node[] = [];
  const rowY = FRAME_PAD_TOP;
  nodes.push(
    childNode(
      "parser",
      "stageNode",
      {
        label: "Request XML",
        sub: stages.parser.sub ?? "salida xml",
        icon: stages.parser.icon ?? "⚙️",
        metrics: stages.parser,
        side: "both",
        hint: PIPELINE_HINTS.request,
      },
      slotPosition(0, rowY, narrow),
      "worker-messaging",
    ),
  );
  externalEndpoints.forEach((ep, index) => {
    nodes.push(
      childNode(
        `external-${ep.name}`,
        "externalEndpointNode",
        {
          name: ep.name,
          label: titleizeEndpointName(ep.name),
          status: ep.status,
          lastCheckedAt: ep.lastCheckedAt,
          changedAt: ep.changedAt,
        },
        slotPosition(index + 1, rowY, narrow),
        "worker-messaging",
      ),
    );
  });
  nodes.push(
    childNode(
      "response",
      "stageNode",
      {
        label: stages.response.label ?? "Response",
        sub: stages.response.sub ?? "ack · api",
        icon: stages.response.icon ?? "✅",
        metrics: stages.response,
        side: "target",
        blockedBy: blockedByDeps,
        hint: PIPELINE_HINTS.response,
      },
      slotPosition(externalEndpoints.length + 1, rowY, narrow),
      "worker-messaging",
    ),
  );
  return nodes;
}

function batchMessagingNodes(
  model: BatchLaneModel,
  externalEndpoints: ExternalEndpoint[],
  narrow: boolean,
): Node[] {
  const nodes: Node[] = [];
  const columns = 2 + externalEndpoints.length;
  model.lanes.forEach((lane, row) => {
    const rowY = batchRowOrigin(row, columns, narrow);
    const batchLabel =
      lane.batchSeq != null ? `lote ${lane.batchSeq}` : lane.fileName;
    const chunkLabel = lane.chunkIndex != null ? `chunk ${lane.chunkIndex}` : null;
    nodes.push(
      childNode(
        `batch-${row}-request`,
        "stageNode",
        {
          label: "Request",
          sub: [batchLabel, chunkLabel].filter(Boolean).join(" · "),
          icon: "⚙️",
          side: "both",
          hint: `${PIPELINE_HINTS.request} ${lane.fileName}`,
          metrics: {
            state: lane.request,
            progressLabel: lane.requestLabel,
          },
        },
        slotPosition(0, rowY, narrow),
        "worker-messaging",
      ),
    );
    externalEndpoints.forEach((ep, index) => {
      nodes.push(
        childNode(
          `batch-${row}-external-${ep.name}`,
          "externalEndpointNode",
          {
            name: ep.name,
            label: titleizeEndpointName(ep.name),
            status: ep.status,
            lastCheckedAt: ep.lastCheckedAt,
            changedAt: ep.changedAt,
          },
          slotPosition(index + 1, rowY, narrow),
          "worker-messaging",
        ),
      );
    });
    const accepted =
      lane.responseLabel === "Aceptado" &&
      lane.acceptedCount != null &&
      lane.acceptedCount > 0
        ? `${lane.responseLabel} · ${lane.acceptedCount}`
        : lane.responseLabel;
    const relying = runStillRelyingOnDeps(lane.response);
    const blocked = relying ? computeBlockedByDeps(externalEndpoints) : [];
    nodes.push(
      childNode(
        `batch-${row}-response`,
        "stageNode",
        {
          label: "Response",
          sub: lane.fileName,
          icon: "✅",
          side: "target",
          hint: PIPELINE_HINTS.response,
          blockedBy: blocked,
          metrics: {
            state: lane.response,
            progressLabel: accepted,
          },
        },
        slotPosition(externalEndpoints.length + 1, rowY, narrow),
        "worker-messaging",
      ),
    );
  });

  if (model.summary) {
    const row = model.lanes.length;
    nodes.push(
      childNode(
        "batch-summary",
        "stageNode",
        {
          label: model.summary.label,
          sub: "resto",
          icon: "⋯",
          side: "both",
          hint: PIPELINE_HINTS.summary,
          metrics: {
            state: worstState(model.summary.request, model.summary.response),
            progressLabel: `${model.summary.hiddenCount} ocultos`,
          },
        },
        slotPosition(0, batchRowOrigin(row, columns, narrow), narrow),
        "worker-messaging",
      ),
    );
  }
  return nodes;
}

export function buildPipelineGraph(
  stages: PipelineStageStatuses,
  externalEndpoints: ExternalEndpoint[] = [],
  narrow = false,
  run: PipelineRunResponse | null = null,
  items: PipelineItemResponse[] = [],
  responseAcks: Map<string, BatchAck> = new Map(),
): { nodes: Node[]; edges: Edge[]; height: number; width: number } {
  const lanes = run == null ? null : deriveChunkLanes(run);
  const batchLanes = run == null ? null : deriveBatchLanes(run, items, responseAcks);
  const rawBlockedByDeps = computeBlockedByDeps(externalEndpoints);
  const stillRelying = runStillRelyingOnDeps(stages.response.state);
  const blockedByDeps = stillRelying ? rawBlockedByDeps : [];

  const chunks = run == null ? new Map<number, ChunkLane>() : chunkLaneLookup(run);
  const parserRows =
    batchLanes != null ? batchParserRowCount(batchLanes, narrow) : parserRowCount(lanes, narrow);
  const parserSize = parserBox(parserRows, narrow);
  const messagingColumns = 2 + externalEndpoints.length;
  const messagingRows =
    batchLanes == null
      ? narrow
        ? messagingColumns
        : 1
      : narrow
        ? batchLanes.lanes.length * messagingColumns + (batchLanes.summary ? 1 : 0)
        : batchLanes.lanes.length + (batchLanes.summary ? 1 : 0);
  const messagingSize = messagingBox(messagingColumns, messagingRows, narrow);

  const parserFrame: FrameBox = narrow
    ? {
        position: { x: 0, y: VERTICAL_SPACING * 2 },
        width: parserSize.width,
        height: parserSize.height,
      }
    : {
        position: { x: HORIZONTAL_SPACING * 2, y: 0 },
        width: parserSize.width,
        height: parserSize.height,
      };

  const messagingFrame: FrameBox = narrow
    ? {
        position: {
          x: 0,
          y: parserFrame.position.y + parserFrame.height + 32,
        },
        width: messagingSize.width,
        height: messagingSize.height,
      }
    : {
        position: {
          x: parserFrame.position.x + parserFrame.width + FRAME_GAP,
          y: Math.max(0, (parserFrame.height - messagingSize.height) / 2),
        },
        width: messagingSize.width,
        height: messagingSize.height,
      };

  const originY = narrow
    ? 0
    : Math.max(0, parserFrame.height / 2 - NODE_HEIGHT / 2);

  const parserSubtitle = [stages.parserTelemetry.progressLabel, stages.workerPersistence.progressLabel]
    .filter((part): part is string => Boolean(part))
    .join(" · ");

  const parserChildren =
    batchLanes != null
      ? batchParserChildren(batchLanes, stages, chunks, narrow)
      : lanes == null
        ? singleParserChildren(stages, narrow)
        : laneParserChildren(lanes, narrow);

  const messagingNodes =
    batchLanes == null
      ? singleMessagingNodes(stages, externalEndpoints, blockedByDeps, narrow)
      : batchMessagingNodes(batchLanes, externalEndpoints, narrow);

  const nodes: Node[] = [
    {
      id: "gcs",
      type: "stageNode",
      zIndex: 2,
      position: { x: 0, y: originY },
      style: { pointerEvents: "auto" },
      data: {
        label: stages.gcs.label ?? "GCS Upload",
        sub: stages.gcs.sub ?? "storage",
        icon: stages.gcs.icon ?? "📦",
        metrics: stages.gcs,
        side: "source",
        hint:
          (stages.gcs.label ?? "GCS Upload") === "BigQuery View"
            ? PIPELINE_HINTS.bigQuery
            : PIPELINE_HINTS.gcs,
      } satisfies StageNodeData,
    },
    {
      id: "orchestrator",
      type: "stageNode",
      zIndex: 2,
      position: narrow
        ? { x: 0, y: VERTICAL_SPACING }
        : { x: HORIZONTAL_SPACING, y: originY },
      style: { pointerEvents: "auto" },
      data: {
        label: stages.orchestrator.label ?? "Orchestrator & Control",
        sub: stages.orchestrator.sub ?? "command · control",
        icon: stages.orchestrator.icon ?? "🎯",
        metrics: stages.orchestrator,
        side: "both",
        hint: PIPELINE_HINTS.orchestrator,
      } satisfies StageNodeData,
    },
    frameNode(
      "worker-parser",
      {
        title: "Worker Parser",
        subtitle: parserSubtitle || undefined,
        description: PIPELINE_HINTS.parserModule,
      },
      parserFrame.position,
      parserFrame.width,
      parserFrame.height,
    ),
    ...parserChildren,
    frameNode(
      "worker-messaging",
      { title: "Worker Messaging", description: PIPELINE_HINTS.messagingModule },
      messagingFrame.position,
      messagingFrame.width,
      messagingFrame.height,
    ),
    ...messagingNodes,
  ];

  const edges: Edge[] = [
    buildStageEdge("gcs-orchestrator", "gcs", "orchestrator", stages.orchestrator.state),
  ];

  if (batchLanes != null) {
    batchLanes.lanes.forEach((lane, row) => {
      const chunk = lane.chunkIndex == null ? undefined : chunks.get(lane.chunkIndex);
      edges.push(
        buildStageEdge(
          `orchestrator-batch-${row}-telemetry`,
          "orchestrator",
          `batch-${row}-telemetry`,
          chunk?.telemetry ?? stages.parserTelemetry.state,
        ),
        buildStageEdge(
          `batch-${row}-telemetry-persistence`,
          `batch-${row}-telemetry`,
          `batch-${row}-persistence`,
          chunk?.persistence ?? stages.workerPersistence.state,
        ),
        buildStageEdge(
          `batch-${row}-persistence-request`,
          `batch-${row}-persistence`,
          `batch-${row}-request`,
          lane.request,
        ),
      );
      appendPartnerEdges(
        edges,
        `batch-${row}-request`,
        `batch-${row}-response`,
        lane.response,
        externalEndpoints,
        `batch-${row}-`,
        runStillRelyingOnDeps(lane.response),
      );
    });
    if (batchLanes.summary) {
      const summaryState = worstState(
        batchLanes.summary.request,
        batchLanes.summary.response,
      );
      edges.push(
        buildStageEdge(
          "orchestrator-batch-summary-parser",
          "orchestrator",
          "batch-summary-parser",
          summaryState,
        ),
        buildStageEdge(
          "batch-summary-parser-messaging",
          "batch-summary-parser",
          "batch-summary",
          summaryState,
        ),
      );
    }
  } else if (lanes == null) {
    edges.push(
      buildStageEdge(
        "orchestrator-parserTelemetry",
        "orchestrator",
        "parserTelemetry",
        stages.parserTelemetry.state,
      ),
      buildStageEdge(
        "parserTelemetry-workerPersistence",
        "parserTelemetry",
        "workerPersistence",
        stages.workerPersistence.state,
      ),
      buildStageEdge(
        "workerPersistence-parser",
        "workerPersistence",
        "parser",
        stages.parser.state,
      ),
    );
    appendPartnerEdges(
      edges,
      "parser",
      "response",
      stages.response.state,
      externalEndpoints,
      "",
      stillRelying,
    );
  } else {
    for (const lane of lanes.lanes) {
      edges.push(
        buildStageEdge(
          `orchestrator-chunk-${lane.chunkIndex}-telemetry`,
          "orchestrator",
          `chunk-${lane.chunkIndex}-telemetry`,
          lane.telemetry,
        ),
        buildStageEdge(
          `chunk-${lane.chunkIndex}-telemetry-persistence`,
          `chunk-${lane.chunkIndex}-telemetry`,
          `chunk-${lane.chunkIndex}-persistence`,
          lane.persistence,
        ),
        buildStageEdge(
          `chunk-${lane.chunkIndex}-persistence-parser`,
          `chunk-${lane.chunkIndex}-persistence`,
          "parser",
          stages.parser.state,
        ),
      );
    }
    if (lanes.summary) {
      const summaryState = worstState(lanes.summary.telemetry, lanes.summary.persistence);
      edges.push(
        buildStageEdge(
          "orchestrator-chunk-summary",
          "orchestrator",
          "chunk-summary",
          summaryState,
        ),
        buildStageEdge(
          "chunk-summary-parser",
          "chunk-summary",
          "parser",
          stages.parser.state,
        ),
      );
    }
    appendPartnerEdges(
      edges,
      "parser",
      "response",
      stages.response.state,
      externalEndpoints,
      "",
      stillRelying,
    );
  }

  const contentBottom = Math.max(
    originY + NODE_HEIGHT,
    (narrow ? VERTICAL_SPACING : originY) + NODE_HEIGHT,
    parserFrame.position.y + parserFrame.height,
    messagingFrame.position.y + messagingFrame.height,
  );
  const contentRight = Math.max(
    NODE_WIDTH,
    (narrow ? 0 : HORIZONTAL_SPACING) + NODE_WIDTH,
    parserFrame.position.x + parserFrame.width,
    messagingFrame.position.x + messagingFrame.width,
  );

  return { nodes, edges, height: contentBottom, width: contentRight };
}

/**
 * Alto del lienzo para que el grafo ocupe el ancho disponible sin bandas vacías
 * arriba y abajo. El grafo de una sola fila es mucho más ancho que alto; un
 * contenedor con alto fijo lo centraba y dejaba el resto en blanco.
 */
export function fittedCanvasHeight(
  viewportWidth: number,
  graphWidth: number,
  graphHeight: number,
): number {
  if (viewportWidth <= 0 || graphWidth <= 0) {
    return Math.min(graphHeight, MAX_CANVAS_HEIGHT);
  }
  const scaled = (viewportWidth / graphWidth) * graphHeight;
  return Math.round(Math.min(MAX_CANVAS_HEIGHT, Math.max(scaled, 160)));
}

export function PipelineDiagram({
  stages,
  run,
  items = [],
  responseAcks,
}: PipelineDiagramProps) {
  const narrow = useIsNarrow();
  const externalEndpoints = useSelector(selectExternalEndpointList);
  const canvasRef = useRef<HTMLDivElement>(null);
  const [viewportWidth, setViewportWidth] = useState(0);

  useEffect(() => {
    const el = canvasRef.current;
    if (!el) return;
    const update = () => setViewportWidth(el.clientWidth);
    update();
    const observer = new ResizeObserver(update);
    observer.observe(el);
    return () => observer.disconnect();
  }, []);

  const { nodes, edges, height, width } = useMemo(
    () => buildPipelineGraph(stages, externalEndpoints, narrow, run, items, responseAcks),
    [stages, externalEndpoints, narrow, run, items, responseAcks],
  );
  const canvasHeight = fittedCanvasHeight(viewportWidth, width, height);

  return (
    <div
      ref={canvasRef}
      className="w-full rounded-2xl border border-border-contrast bg-background-sunken bg-gradient-shell overflow-hidden"
      style={{ height: canvasHeight }}
    >
      <ReactFlow
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
        fitView
        fitViewOptions={{ padding: 0.04 }}
        minZoom={0.15}
        maxZoom={1.25}
        proOptions={{ hideAttribution: true }}
        panOnDrag
        zoomOnDoubleClick={false}
        nodesDraggable={false}
        nodesConnectable={false}
        elementsSelectable={false}
      >
        <Background gap={24} size={1.5} color="rgba(108, 92, 231, 0.15)" />
        <Controls
          showInteractive={false}
          className="!border !border-border-contrast !bg-background-raised !shadow-soft [&_button]:!bg-background-raised [&_button]:!border-border-contrast [&_button]:!text-foreground-muted [&_button:hover]:!bg-primary-soft [&_button:hover]:!text-primary"
        />
      </ReactFlow>
    </div>
  );
}
