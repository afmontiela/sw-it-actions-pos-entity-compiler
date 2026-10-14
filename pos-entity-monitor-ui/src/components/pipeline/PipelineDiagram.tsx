import { useEffect, useMemo, useState } from "react";
import ReactFlow, {
  Background,
  Controls,
  MarkerType,
  type Edge,
  type Node,
} from "reactflow";
import "reactflow/dist/style.css";
import { stageNodeTypes, type StageNodeData } from "./StageNode";
import type {
  PipelineStageStatuses,
  StageState,
} from "@/utils/computeStageStatus";

interface PipelineDiagramProps {
  stages: PipelineStageStatuses;
}

const HORIZONTAL_SPACING = 290;
const VERTICAL_SPACING = 180;

/**
 * Color del edge según el estado del nodo destino. Permite leer el flujo
 * de izquierda a derecha SIN leer texto: verde→verde→verde = COMPLETED,
 * verde→pink pulsante→gris = IN_PROGRESS, verde→rojo = STALLED, etc.
 */
function edgeStroke(state: StageState): string {
  switch (state) {
    case "completed":
      return "var(--color-status-success)";
    case "active":
      return "var(--color-primary)";
    case "error":
      return "var(--color-status-danger)";
    case "pending":
    default:
      // Soft gris sobre fondo claro — visible pero no demanda atención.
      return "rgba(45, 44, 79, 0.15)";
  }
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

export function PipelineDiagram({ stages }: PipelineDiagramProps) {
  const narrow = useIsNarrow();

  const nodes = useMemo<Node<StageNodeData>[]>(() => {
    const definitions: Array<{
      id: string;
      data: StageNodeData;
    }> = [
      {
        id: "gcs",
        data: {
          label: "GCS Upload",
          sub: "storage",
          icon: "📦",
          metrics: stages.gcs,
          side: "source",
        },
      },
      {
        id: "orchestrator",
        data: {
          label: "Orchestrator",
          sub: "command",
          icon: "🎯",
          metrics: stages.orchestrator,
          side: "both",
        },
      },
      {
        id: "parser",
        data: {
          label: "Worker — Parser",
          sub: "request · xml",
          icon: "⚙️",
          metrics: stages.parser,
          side: "both",
        },
      },
      {
        id: "response",
        data: {
          label: "Worker — Response",
          sub: "ack · api",
          icon: "✅",
          metrics: stages.response,
          side: "target",
        },
      },
    ];

    return definitions.map((d, idx) => ({
      id: d.id,
      type: "stageNode",
      data: d.data,
      position: narrow
        ? { x: 0, y: idx * VERTICAL_SPACING }
        : { x: idx * HORIZONTAL_SPACING, y: 0 },
    }));
  }, [narrow, stages]);

  const edges = useMemo<Edge[]>(() => {
    const buildEdge = (
      id: string,
      source: string,
      target: string,
      targetState: StageState,
    ): Edge => {
      const stroke = edgeStroke(targetState);
      const isActive = targetState === "active";
      return {
        id,
        source,
        target,
        animated: isActive || targetState === "pending",
        style: {
          stroke,
          strokeWidth: isActive ? 3 : 2,
          filter: isActive ? `drop-shadow(0 0 6px ${stroke})` : undefined,
        },
        markerEnd: {
          type: MarkerType.ArrowClosed,
          color: stroke,
          width: 18,
          height: 18,
        },
      };
    };
    return [
      buildEdge("gcs-orchestrator", "gcs", "orchestrator", stages.orchestrator.state),
      buildEdge("orchestrator-parser", "orchestrator", "parser", stages.parser.state),
      buildEdge("parser-response", "parser", "response", stages.response.state),
    ];
  }, [stages]);

  return (
    <div
      className="w-full rounded-2xl border border-border-contrast bg-background-sunken bg-gradient-shell overflow-hidden"
      style={{ height: narrow ? 760 : 360 }}
    >
      <ReactFlow
        nodes={nodes}
        edges={edges}
        nodeTypes={stageNodeTypes}
        fitView
        fitViewOptions={{ padding: 0.25 }}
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
