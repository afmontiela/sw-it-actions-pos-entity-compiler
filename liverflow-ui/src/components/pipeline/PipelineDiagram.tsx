import { useEffect, useMemo, useState } from "react";
import ReactFlow, {
  Background,
  Controls,
  MarkerType,
  type Edge,
  type Node,
} from "reactflow";
import "reactflow/dist/style.css";
import { useSelector } from "react-redux";
import {
  ExternalEndpointNode,
  computeBlockedByDeps,
  externalEdgeStroke,
  runStillRelyingOnDeps,
  titleizeEndpointName,
  type ExternalEndpointNodeData,
} from "./ExternalEndpointNode";
import { stageNodeTypes, type StageNodeData } from "./StageNode";
import { selectExternalEndpointList } from "@/features/externalHealth/externalHealthSlice";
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
    case "skipped":
      return "rgba(45, 44, 79, 0.25)";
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

// Registramos TODOS los node-types usados por el diagrama en un objeto estable (fuera
// del componente) — React Flow pide que `nodeTypes` sea referencialmente estable para
// evitar remounts a cada render.
const nodeTypes = {
  ...stageNodeTypes,
  externalEndpointNode: ExternalEndpointNode,
};

export function PipelineDiagram({ stages }: PipelineDiagramProps) {
  const narrow = useIsNarrow();
  const externalEndpoints = useSelector(selectExternalEndpointList);

  // `response` NO puede completarse si una dep externa está DOWN — el messaging-worker
  // llama a Estate Manager y publica la respuesta en el topic `worker-messaging-response`
  // que `response` consume. Si EM está caído, no llegan responses y el stage queda
  // bloqueado. `computeBlockedByDeps` filtra sólo DOWN (UNKNOWN NO cuenta — sería
  // prematuro bloquear antes del primer probe).
  const rawBlockedByDeps = useMemo<string[]>(
    () => computeBlockedByDeps(externalEndpoints),
    [externalEndpoints],
  );

  // El badge "⚠ bloqueado" + los edges en rojo sólo son relevantes si el run
  // AÚN depende del partner externo. Si `response` ya se completó (o terminó
  // en error final por STALLED/PARTIAL), el status actual de EM es histórico y
  // mostrarlo como "bloqueando" sería engañoso — p.ej. un run que terminó al
  // 100% hace una hora no está "bloqueado" ahora porque EM se cayó recién.
  // El nodo del EM y el chip del topbar siguen reflejando el status actual
  // porque es información útil per se.
  const stillRelying = runStillRelyingOnDeps(stages.response.state);

  const blockedByDeps = useMemo<string[]>(
    () => (stillRelying ? rawBlockedByDeps : []),
    [stillRelying, rawBlockedByDeps],
  );

  const externalCount = externalEndpoints.length;

  // Layout INLINE del pipeline: gcs → orch → parser → ep1 → ... → epN → response.
  // Las posiciones de los stages fijos (gcs, orch, parser) nunca cambian; `response`
  // se desplaza a la derecha N posiciones para hacerle espacio a los endpoints
  // externos entre `parser` y él. Cuando N=0 el diagrama queda idéntico al original
  // de 4 stages.
  const stageNodes = useMemo<Node<StageNodeData>[]>(() => {
    const definitions: Array<{
      id: string;
      indexOffset: number; // posición final = baseIdx + indexOffset
      data: StageNodeData;
    }> = [
      {
        id: "gcs",
        indexOffset: 0, // fijo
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
        indexOffset: 0,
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
        indexOffset: 0,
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
        // response se desplaza a la derecha N casillas para dejar espacio a los
        // nodos externos entre parser y él.
        indexOffset: externalCount,
        data: {
          label: "Worker — Response",
          sub: "ack · api",
          icon: "✅",
          metrics: stages.response,
          side: "target",
          // El badge "⚠ bloqueado" aparece cuando algún endpoint externo está DOWN.
          // Semánticamente: response consume del topic `worker-messaging-response`,
          // que sólo recibe mensajes cuando EM responde — EM DOWN ⇒ sin responses
          // ⇒ response se queda en "en progreso..." indefinidamente.
          blockedBy: blockedByDeps,
        },
      },
    ];

    // Las primeras 3 definiciones ocupan índices 0, 1, 2. response ocupa 3 + N.
    const baseIndices: Record<string, number> = {
      gcs: 0,
      orchestrator: 1,
      parser: 2,
      response: 3,
    };
    return definitions.map((d) => {
      const finalIdx = baseIndices[d.id]! + d.indexOffset;
      return {
        id: d.id,
        type: "stageNode",
        data: d.data,
        position: narrow
          ? { x: 0, y: finalIdx * VERTICAL_SPACING }
          : { x: finalIdx * HORIZONTAL_SPACING, y: 0 },
      };
    });
  }, [narrow, stages, externalCount, blockedByDeps]);

  // Nodos externos — insertados INLINE entre parser (idx=2) y response (idx=3+N).
  // El endpoint `i` ocupa el índice `3 + i`.
  const externalNodes = useMemo<Node<ExternalEndpointNodeData>[]>(() => {
    return externalEndpoints.map((ep, i) => {
      const inlineIdx = 3 + i;
      return {
        id: `external-${ep.name}`,
        type: "externalEndpointNode",
        data: {
          name: ep.name,
          label: titleizeEndpointName(ep.name),
          status: ep.status,
          lastCheckedAt: ep.lastCheckedAt,
          changedAt: ep.changedAt,
        },
        position: narrow
          ? { x: 0, y: inlineIdx * VERTICAL_SPACING }
          : { x: inlineIdx * HORIZONTAL_SPACING, y: 0 },
      };
    });
  }, [narrow, externalEndpoints]);

  // Combinamos los nodos — `Node<unknown>[]` es la unión más laxa que acepta React Flow.
  const nodes = useMemo<Node[]>(
    () => [...stageNodes, ...externalNodes] as Node[],
    [stageNodes, externalNodes],
  );

  const edges = useMemo<Edge[]>(() => {
    const buildStageEdge = (
      id: string,
      source: string,
      target: string,
      targetState: StageState,
    ): Edge => {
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
    };

    // Edges fijos del pipeline — gcs → orchestrator → parser son los que SIEMPRE existen
    // sin importar las deps externas.
    const result: Edge[] = [
      buildStageEdge("gcs-orchestrator", "gcs", "orchestrator", stages.orchestrator.state),
      buildStageEdge("orchestrator-parser", "orchestrator", "parser", stages.parser.state),
    ];

    if (externalEndpoints.length === 0) {
      // Sin deps externas: parser → response directo (comportamiento legacy).
      result.push(
        buildStageEdge("parser-response", "parser", "response", stages.response.state),
      );
      return result;
    }

    // Con N deps externas: cadena inline parser → ep1 → ... → epN → response.
    // Todos los edges de la cadena son DASHED (indica "pasa por partner externo").
    // Color de cada edge: por el status del endpoint "pivote" — el que determina
    // si los datos pueden fluir por ese tramo. Convención:
    //   - parser → ep_i: color por ep_i.status (el edge representa "¿llega a ep_i?")
    //   - ep_i → ep_(i+1): color por ep_(i+1).status
    //   - ep_N → response: si ep_N está DOWN y el run AÚN depende de ello,
    //     dashed-danger; si está UP/UNKNOWN o el run ya se completó, usar el
    //     color del response.state (verde para completado, etc).
    // Si `runStillRelyingOnDeps` es false (run ya terminó, con o sin éxito), el
    // status actual de EM es histórico — las edges toman el color del response.state
    // y no se pintan rojas aunque EM esté DOWN "ahora mismo".
    const chain = [
      "parser",
      ...externalEndpoints.map((ep) => `external-${ep.name}`),
      "response",
    ];
    for (let i = 0; i < chain.length - 1; i += 1) {
      const src = chain[i]!;
      const dst = chain[i + 1]!;
      const isLastToResponse = dst === "response";
      // "ep pivote" del edge: el endpoint cuyo status determina si este tramo fluye.
      const pivotEp = isLastToResponse
        ? externalEndpoints[externalEndpoints.length - 1]!
        : externalEndpoints[i]!; // i cubre los índices 0..N-1 para src=parser,ep1,...,ep_{N-1}
      // Un edge se trata como "actualmente bloqueado" sólo si el pivote está DOWN
      // Y el run depende aún del partner. En runs completados/omitidos, EM DOWN es contexto,
      // no bloqueador.
      const isDown = pivotEp.status === "DOWN" && stillRelying;
      const isResponseActive = stages.response.state === "active";
      let stroke: string;
      if (isDown) {
        stroke = externalEdgeStroke("DOWN");
      } else if (
        stages.response.state === "skipped" ||
        stages.response.state === "pending"
      ) {
        stroke = edgeStroke(stages.response.state);
      } else if (isLastToResponse) {
        stroke = edgeStroke(stages.response.state);
      } else if (stillRelying) {
        stroke = externalEdgeStroke(pivotEp.status);
      } else {
        // Run completo/errored/skipped — los edges "a través del partner" ya cumplieron
        // su rol histórico. Pintamos igual que el stage response (verde si completed,
        // rojo si error final, gris tenue si skipped).
        stroke = edgeStroke(stages.response.state);
      }
      result.push({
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
    return result;
  }, [stages, externalEndpoints, stillRelying]);

  // Alto del contenedor:
  //   - landscape: siempre 360 — todos los nodos (stages + externos inline) viven en
  //     y=0, se extienden horizontalmente. React Flow `fitView` compensa el ancho.
  //   - narrow: cada nodo (stage o externo) añade una "fila" de 180px al stack vertical.
  const totalNodes = 4 + externalEndpoints.length; // 4 stages + N externos
  const narrowHeight = totalNodes * VERTICAL_SPACING + 40;
  return (
    <div
      className="w-full rounded-2xl border border-border-contrast bg-background-sunken bg-gradient-shell overflow-hidden"
      style={{ height: narrow ? narrowHeight : 360 }}
    >
      <ReactFlow
        nodes={nodes}
        edges={edges}
        nodeTypes={nodeTypes}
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
