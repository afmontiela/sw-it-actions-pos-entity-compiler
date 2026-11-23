import { Handle, Position, type NodeProps } from "reactflow";
import { motion } from "framer-motion";
import { clsx } from "clsx";
import { HoverTip, HelpMark } from "./HoverTip";
import { PIPELINE_HINTS } from "./pipelineHints";

import type { ExternalEndpointStatus } from "@/features/externalHealth/externalHealthSlice";
import { formatRelative } from "@/utils/formatTimestamp";

export interface ExternalEndpointNodeData {
  /** Nombre crudo del endpoint (p.ej. `estate-manager`). */
  name: string;
  /** Label visible — ya "titleized" por el caller (p.ej. `Estate Manager`). */
  label: string;
  status: ExternalEndpointStatus;
  lastCheckedAt: string | null;
  changedAt: string | null;
}

/**
 * Nodo específico para endpoints externos (p.ej. Estate Manager). Se renderiza
 * **INLINE** en el pipeline entre `parser` (Request) y `response` (Response),
 * no colgando aparte — porque semánticamente es un eslabón real del flujo: el
 * messaging-worker toma el XML del parser, llama a EM, EM responde, y la
 * respuesta vuelve al `response` listener vía Pub/Sub. Si EM está caído, el
 * `response` nunca recibe nada y queda en progreso indefinidamente.
 *
 * Diferencias visuales respecto al `StageNode`:
 *   - Rounded `rounded-3xl` (vs `rounded-2xl` del stage) para que sea leído
 *     como "no-stage del monitor" — es un partner externo.
 *   - Ícono "cloud" SVG en vez de emoji.
 *   - Mapea `UP`/`DOWN`/`UNKNOWN` directamente a tokens semánticos
 *     (status-success / status-danger / neutral) — es una dimensión ortogonal
 *     al estado de ejecución de los stages (active/completed/etc.).
 *
 * Handles: estándar inline (`target` en Left, `source` en Right). React Flow
 * los conecta automáticamente a los edges del pipeline, igual que los stage
 * nodes vecinos.
 */
const containerStyles: Record<ExternalEndpointStatus, string> = {
  UP: "border-status-success/60 bg-status-success/5 shadow-lift-success",
  DOWN: "border-status-danger/70 bg-status-danger/5 shadow-lift-danger",
  UNKNOWN: "border-border-contrast bg-background-sunken",
};

const iconCircleStyles: Record<ExternalEndpointStatus, string> = {
  UP: "bg-status-success text-foreground-onPrimary shadow-soft",
  DOWN: "bg-status-danger text-foreground-onPrimary shadow-soft",
  UNKNOWN: "bg-background-sunken text-foreground-subtle border border-border-contrast",
};

const dotStyles: Record<ExternalEndpointStatus, string> = {
  UP: "bg-status-success",
  DOWN: "bg-status-danger animate-pulse",
  UNKNOWN: "bg-foreground-subtle",
};

const statusLabel: Record<ExternalEndpointStatus, string> = {
  UP: "arriba",
  DOWN: "caído",
  UNKNOWN: "sin probe",
};

const statusLabelColor: Record<ExternalEndpointStatus, string> = {
  UP: "text-status-success",
  DOWN: "text-status-danger",
  UNKNOWN: "text-foreground-subtle",
};

const handleColor: Record<ExternalEndpointStatus, string> = {
  UP: "!bg-status-success",
  DOWN: "!bg-status-danger",
  UNKNOWN: "!bg-foreground-subtle",
};

export function ExternalEndpointNode({
  data,
}: NodeProps<ExternalEndpointNodeData>) {
  const { status, label, lastCheckedAt, changedAt } = data;
  const pulse = status === "DOWN";

  // Construir el tooltip (title HTML nativo) con los detalles — útil cuando el nodo
  // se muestra en viewports chicos donde no cabe toda la info en el card.
  const tooltipParts: string[] = [PIPELINE_HINTS.estateManager, `${label}: ${status}`];
  if (changedAt) tooltipParts.push(`cambió a este estado hace ${formatRelative(changedAt)}`);
  if (lastCheckedAt) tooltipParts.push(`último probe hace ${formatRelative(lastCheckedAt)}`);
  const tooltip = tooltipParts.join(" ");

  return (
    <HoverTip text={tooltip}>
    <motion.div
      // Pulso de scale sólo cuando DOWN — llamada a la atención.
      animate={pulse ? { scale: [1, 1.03, 1] } : { scale: 1 }}
      transition={{
        duration: 2,
        repeat: pulse ? Infinity : 0,
        ease: "easeInOut",
      }}
      className={clsx(
        "min-w-[220px] max-w-[240px] rounded-3xl border-2 p-4 transition-all",
        containerStyles[status],
      )}
      data-testid="external-endpoint-node"
      data-status={status}
    >
      {/* Handles inline — target (Left) para recibir del parser o del endpoint
          anterior; source (Right) para enviar al response o al siguiente endpoint.
          React Flow auto-conecta los edges al único handle de cada tipo. */}
      <Handle
        type="target"
        position={Position.Left}
        className={clsx(
          "!h-3 !w-3 !border-2 !border-background-raised",
          handleColor[status],
        )}
      />
      <Handle
        type="source"
        position={Position.Right}
        className={clsx(
          "!h-3 !w-3 !border-2 !border-background-raised",
          handleColor[status],
        )}
      />

      <div className="flex items-start gap-3">
        <div
          aria-hidden
          className={clsx(
            "flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl text-xl transition-all",
            iconCircleStyles[status],
          )}
        >
          {/* Nube SVG inline — un partner externo no es parte de nuestro pipeline. */}
          <svg
            xmlns="http://www.w3.org/2000/svg"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="h-6 w-6"
          >
            <path d="M18 10a5 5 0 0 0-9.9-1A4 4 0 1 0 6 17h12a3 3 0 0 0 0-7Z" />
          </svg>
        </div>
        <div className="min-w-0 flex-1 pt-0.5">
          <div className="text-[10px] uppercase tracking-widest text-foreground-subtle font-semibold">
            partner · api externa
          </div>
          <div className="mt-0.5 flex items-start gap-2 text-sm font-bold leading-tight text-foreground">
            <span>{label}</span>
            <HelpMark />
          </div>
        </div>
      </div>

      <div className="mt-3 flex items-center gap-2 border-t border-border-contrast-soft pt-2.5">
        <span
          aria-hidden
          className={clsx("h-2 w-2 shrink-0 rounded-full", dotStyles[status])}
        />
        <span
          className={clsx(
            "text-xs font-semibold uppercase tracking-wide",
            statusLabelColor[status],
          )}
        >
          {statusLabel[status]}
        </span>
      </div>

      {(lastCheckedAt || changedAt) && (
        <div className="mt-1.5 flex flex-col gap-0.5 text-[11px]">
          {changedAt && status !== "UNKNOWN" && (
            <span className="font-mono text-foreground">
              {status === "DOWN" ? "DOWN" : "UP"} desde {formatRelative(changedAt)}
            </span>
          )}
          {lastCheckedAt && (
            <span className="text-foreground-subtle">
              último probe {formatRelative(lastCheckedAt)}
            </span>
          )}
        </div>
      )}
    </motion.div>
    </HoverTip>
  );
}

export const externalEndpointNodeTypes = {
  externalEndpointNode: ExternalEndpointNode,
};

// --- Pure helpers (exported for unit tests) --------------------------------------

/** "estate-manager" → "Estate Manager". */
export function titleizeEndpointName(name: string): string {
  return name
    .split(/[-_]+/)
    .map((part) => (part ? part[0]!.toUpperCase() + part.slice(1) : ""))
    .join(" ");
}

/** Color de un edge que conecta un endpoint externo con `response`, derivado del
 * status del endpoint. */
export function externalEdgeStroke(status: ExternalEndpointStatus): string {
  switch (status) {
    case "UP":
      return "var(--color-status-success)";
    case "DOWN":
      return "var(--color-status-danger)";
    case "UNKNOWN":
    default:
      return "rgba(45, 44, 79, 0.3)";
  }
}

/**
 * Dada una lista de endpoints externos, retorna los nombres (ya titleized) de
 * los que están DOWN. Esta lista alimenta el prop `blockedBy` del `StageNode`
 * de `response`, que a su vez renderiza el badge "⚠ bloqueado" + override de
 * borde a warning.
 *
 * Semánticamente: `response` no puede completarse mientras algún endpoint del
 * que depende (hoy sólo Estate Manager) esté caído, porque los replies que
 * `response` consume del topic `worker-messaging-response` vienen del partner
 * externo. Un endpoint UNKNOWN (bootstrap, aún sin probe) NO cuenta como DOWN —
 * sería prematuro bloquear visualmente antes del primer probe.
 *
 * **Importante**: el caller debe gating adicional con {@link runStillRelyingOnDeps}
 * para que runs ya completados o errored no muestren el badge por estar EM caído
 * "ahora" — para ese tipo de run, el status actual de EM es contexto histórico,
 * no un bloqueador relevante.
 */
export function computeBlockedByDeps(
  endpoints: Array<{ name: string; status: ExternalEndpointStatus }>,
): string[] {
  return endpoints
    .filter((ep) => ep.status === "DOWN")
    .map((ep) => titleizeEndpointName(ep.name));
}

/**
 * Determina si un run todavía depende de las deps externas para completarse.
 * Sólo tiene sentido mostrar el badge "⚠ bloqueado" (y pintar edges en rojo
 * cuando EM está DOWN) si el `response` stage aún está esperando datos:
 *
 *   - `pending` / `active` → sigue esperando → EM caída SÍ bloquea → mostrar
 *   - `completed`          → ya terminó al 100% → EM caída es contexto histórico → NO
 *   - `error`              → terminó en falla final (STALLED/PARTIAL) → el error
 *                             de ejecución ya tiene su propio indicador visual
 *                             (borde rojo del stage); añadir el badge "bloqueado"
 *                             encima sería ruido conflictivo → NO
 *
 * El tipo de parámetro es `string` en vez de `StageState` para evitar un ciclo de
 * imports con `utils/computeStageStatus`; los únicos valores legales son los 4 de
 * `StageState`, verificado en el único call-site (`PipelineDiagram`).
 */
export function runStillRelyingOnDeps(responseState: string): boolean {
  return responseState === "active" || responseState === "pending";
}
