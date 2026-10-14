import { Handle, Position, type NodeProps } from "reactflow";
import { motion } from "framer-motion";
import { clsx } from "clsx";
import type { StageMetrics } from "@/utils/computeStageStatus";
import { formatRelative } from "@/utils/formatTimestamp";

export interface StageNodeData {
  label: string;
  sub?: string;
  // Icono grande (emoji) para identificar la etapa de un vistazo sin leer.
  icon?: string;
  metrics: StageMetrics;
  side?: "source" | "target" | "both";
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
} as const;

const iconCircleStyles = {
  pending: "bg-background-sunken text-foreground-subtle",
  active: "bg-gradient-primary text-foreground-onPrimary shadow-soft",
  completed: "bg-status-success text-foreground-onPrimary shadow-soft",
  error: "bg-status-danger text-foreground-onPrimary shadow-soft",
} as const;

const dotStyles = {
  pending: "bg-foreground-subtle",
  active: "bg-primary animate-pulse",
  completed: "bg-status-success",
  error: "bg-status-danger",
} as const;

const stateLabel = {
  pending: "pendiente",
  active: "en progreso",
  completed: "completado",
  error: "detenido",
} as const;

const stateLabelColor = {
  pending: "text-foreground-subtle",
  active: "text-primary",
  completed: "text-status-success",
  error: "text-status-danger",
} as const;

const handleColor = {
  pending: "!bg-foreground-subtle",
  active: "!bg-primary",
  completed: "!bg-status-success",
  error: "!bg-status-danger",
} as const;

export function StageNode({ data }: NodeProps<StageNodeData>) {
  const { metrics } = data;
  const showPulse = metrics.state === "active";

  return (
    <motion.div
      // Pulse scale sólo en activo para llamar la atención al nodo "vivo".
      animate={showPulse ? { scale: [1, 1.02, 1] } : { scale: 1 }}
      transition={{
        duration: 2,
        repeat: showPulse ? Infinity : 0,
        ease: "easeInOut",
      }}
      className={clsx(
        "min-w-[220px] max-w-[240px] rounded-2xl border-2 p-4 transition-all",
        stateStyles[metrics.state],
      )}
    >
      {data.side !== "source" && (
        <Handle
          type="target"
          position={Position.Left}
          className={clsx("!h-3 !w-3 !border-2 !border-background-raised", handleColor[metrics.state])}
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
          <div className="text-sm font-bold text-foreground leading-tight mt-0.5">
            {data.label}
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
  );
}

export const stageNodeTypes = {
  stageNode: StageNode,
};
