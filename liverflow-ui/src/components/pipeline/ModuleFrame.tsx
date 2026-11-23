import type { NodeProps } from "reactflow";
import { HoverTip, HelpMark } from "./HoverTip";

export interface ModuleFrameData {
  title: string;
  subtitle?: string;
  /** Qué hace el módulo, en lenguaje de operación. */
  description: string;
}

/**
 * Marco de un módulo del pipeline (Worker Parser, Worker Messaging).
 * Los nodos de etapa son hermanos con `parentNode` y se pintan encima.
 */
export function ModuleFrame({ data }: NodeProps<ModuleFrameData>) {
  return (
    <div
      className="pointer-events-none h-full w-full rounded-3xl border-glass bg-background-overlay/40"
      data-testid="module-frame"
    >
      <HoverTip text={data.description} className="pointer-events-auto px-4 pt-3">
        <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-widest text-foreground-muted">
          <span>{data.title}</span>
          <HelpMark />
        </div>
        {data.subtitle && (
          <div className="text-[11px] font-normal normal-case tracking-normal text-foreground-subtle">
            {data.subtitle}
          </div>
        )}
      </HoverTip>
    </div>
  );
}
