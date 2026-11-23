import { Handle, Position, type NodeProps } from "reactflow";
import { motion } from "framer-motion";
import { clsx } from "clsx";
import { HoverTip, HelpMark } from "./HoverTip";
import type { StageMetrics } from "@/utils/computeStageStatus";
import { formatRelative } from "@/utils/formatTimestamp";

export interface StageNodeData {
  label: string;
  sub?: string;
  // Icono grande (emoji) para identificar la etapa de un vistazo sin leer.
  icon?: string;
  metrics: StageMetrics;
  side?: "source" | "target" | "both";
  /**
   * Si no es `undefined` ni vacío, se renderiza un badge "⚠ bloqueado" sobre el
   * nodo + se override el borde a `warning`, señalando que el stage no puede
   * funcionar correctamente mientras estas dependencias estén caídas. El estado
   * subyacente del stage (`metrics.state`) NO se modifica — típicamente queda en
   * `active` porque sigue esperando datos que no van a llegar, y el label
   * natural "en progreso" complementa el badge contextual.
   *
   * Caso de uso: `response` depende de que Estate Manager esté UP para que
   * lleguen los responses del messaging-worker. Si EM está DOWN, response queda
   * en progreso indefinidamente y el badge explica por qué.
   */
  blockedBy?: string[];
  /** Qué hace esta caja, en lenguaje de operación. */
  hint?: string;
}

/**
 * Nodes estilo "dashboard friendly": card blanca con círculo de icono violeta
 * (como las KPI tiles del dashboard de referencia). Border y mini-glow cambian
 * según el estado para que la lectura sea visual.
 */
const stateStyles = {
  pending:
    "border-border-contrast bg-background-raised opacity-80",
  active:
    "border-primary bg-background-raised shadow-lift",
  completed:
    "border-status-success/50 bg-background-raised shadow-lift-success",
  error:
    "border-status-danger/60 bg-background-raised shadow-lift-danger",
  skipped:
    "border-dashed border-border-contrast bg-background-raised/70 opacity-75",
} as const;

const iconCircleStyles = {
  pending: "bg-background-sunken text-foreground-subtle",
  active: "bg-gradient-primary text-foreground-onPrimary shadow-soft",
  completed: "bg-status-success text-foreground-onPrimary shadow-soft",
  error: "bg-status-danger text-foreground-onPrimary shadow-soft",
  skipped:
    "bg-background-sunken text-foreground-subtle border border-dashed border-border-contrast",
} as const;

const dotStyles = {
  pending: "bg-foreground-subtle",
  active: "bg-primary animate-pulse",
  completed: "bg-status-success",
  error: "bg-status-danger",
  skipped: "bg-foreground-subtle/60",
} as const;

const stateLabel = {
  pending: "pendiente",
  active: "en progreso",
  completed: "completado",
  error: "detenido",
  skipped: "omitido",
} as const;

const stateLabelColor = {
  pending: "text-foreground-subtle",
  active: "text-primary",
  completed: "text-status-success",
  error: "text-status-danger",
  skipped: "text-foreground-subtle",
} as const;

const handleColor = {
  pending: "!bg-foreground-subtle",
  active: "!bg-primary",
  completed: "!bg-status-success",
  error: "!bg-status-danger",
  skipped: "!bg-foreground-subtle/60",
} as const;

export function StageNode({ data }: NodeProps<StageNodeData>) {
  const { metrics } = data;
  const blocked = (data.blockedBy ?? []).length > 0;
  // Pulso en activo O cuando está bloqueado por dependencia caída (urgencia).
  const showPulse = metrics.state === "active" || blocked;

  // Cuando está bloqueado, el borde warning sobreescribe el de estado — el
  // operador necesita saber "este stage no puede terminar" antes que "fue iniciado".
  const containerClass = blocked
    ? "border-status-warning bg-background-raised shadow-lift-warning"
    : stateStyles[metrics.state];

  return (
    <HoverTip text={data.hint}>
    <motion.div
      animate={showPulse ? { scale: [1, 1.02, 1] } : { scale: 1 }}
      transition={{
        duration: 2,
        repeat: showPulse ? Infinity : 0,
        ease: "easeInOut",
      }}
      className={clsx(
        "relative min-w-[220px] max-w-[240px] rounded-2xl border-2 p-4 transition-all",
        containerClass,
      )}
      data-blocked={blocked ? "true" : "false"}
      data-state={metrics.state}
    >
      {blocked && (
        <div
          className="absolute -top-2 -right-2 z-10 flex items-center gap-1 rounded-full border border-status-warning bg-status-warning px-2 py-0.5 text-[10px] font-bold uppercase tracking-wide text-foreground-onPrimary shadow-soft"
          title={`Dependencia externa caída: ${(data.blockedBy ?? []).join(", ")}. Este stage no puede funcionar correctamente hasta que vuelva.`}
          data-testid="stage-blocked-badge"
        >
          <svg
            xmlns="http://www.w3.org/2000/svg"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2.5"
            strokeLinecap="round"
            strokeLinejoin="round"
            className="h-3 w-3"
          >
            <path d="M12 9v4m0 4h.01" />
            <path d="M10.29 3.86 1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z" />
          </svg>
          bloqueado
        </div>
      )}

      {data.side !== "source" && (
        <Handle
          type="target"
          position={Position.Left}
          className={clsx(
            "!h-3 !w-3 !border-2 !border-background-raised",
            blocked ? "!bg-status-warning" : handleColor[metrics.state],
          )}
        />
      )}

      <div className="flex items-start gap-3">
        {data.icon && (
          <div
            aria-hidden
            className={clsx(
              "flex h-12 w-12 shrink-0 items-center justify-center rounded-2xl text-xl transition-all",
              iconCircleStyles[metrics.state],
            )}
          >
            {data.icon}
          </div>
        )}
        <div className="min-w-0 flex-1 pt-0.5">
          <div className="text-[10px] uppercase tracking-widest text-foreground-subtle font-semibold">
            {data.sub ?? "stage"}
          </div>
          <div className="mt-0.5 flex items-start gap-2">
            <div className="text-sm font-bold text-foreground leading-tight">
              {data.label}
            </div>
            {data.hint && <HelpMark />}
          </div>
        </div>
      </div>

      <div className="mt-3 flex items-center gap-2 border-t border-border-contrast-soft pt-2.5">
        <span
          aria-hidden
          className={clsx("h-2 w-2 shrink-0 rounded-full", dotStyles[metrics.state])}
        />
        <span className={clsx("text-xs font-semibold uppercase tracking-wide", stateLabelColor[metrics.state])}>
          {stateLabel[metrics.state]}
        </span>
      </div>

      {(metrics.progressLabel || metrics.timestamp) && (
        <div className="mt-1.5 flex flex-col gap-0.5 text-[11px]">
          {metrics.progressLabel && (
            <span className="font-mono text-foreground">
              {metrics.progressLabel}
            </span>
          )}
          {metrics.timestamp && (
            <span className="text-foreground-subtle">
              {formatRelative(metrics.timestamp)}
            </span>
          )}
        </div>
      )}

      {data.side !== "target" && (
        <Handle
          type="source"
          position={Position.Right}
          className={clsx("!h-3 !w-3 !border-2 !border-background-raised", handleColor[metrics.state])}
        />
      )}
    </motion.div>
    </HoverTip>
  );
}

export const stageNodeTypes = {
  stageNode: StageNode,
};
