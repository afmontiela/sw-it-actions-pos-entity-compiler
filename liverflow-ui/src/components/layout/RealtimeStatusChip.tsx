import { clsx } from "clsx";
import { useReducedMotion } from "framer-motion";
import { useSelector } from "react-redux";

import {
  selectIsFallbackActive,
  selectIsRealtimeConnected,
} from "@/features/realtime/realtimeSlice";

/**
 * Chip visible en el topbar que refleja el estado del canal WebSocket al monitor.
 *
 * Estados visibles (3):
 *   `en vivo`     → `connected=true`. Punto verde sólido con pulso sutil (si no hay
 *                   `prefers-reduced-motion`), fondo success-tinted. "Push updates ON".
 *   `polling`     → `connected=false && fallbackActive=true`. Círculo border-only
 *                   violeta, fondo neutral. "Caímos al polling REST cada 5s".
 *   `reconectando`→ `connected=false && fallbackActive=false`. Punto amber opaco
 *                   dentro de la ventana de gracia. "Esperamos reconexión antes de
 *                   bajar a polling".
 *
 * `aria-label` describe el estado para lectores de pantalla; el texto visible es
 * corto (chip compacto) y acompaña al indicador visual. `aria-live="polite"` sobre
 * el host del chip aseguraría que los cambios se anuncien, pero el chip vive en el
 * topbar persistente — anunciar cada cambio sería ruidoso. Dejamos `aria-live` fuera
 * y confiamos en que un operador que necesite el estado lo lea bajo demanda.
 */
export function RealtimeStatusChip() {
  const connected = useSelector(selectIsRealtimeConnected);
  const fallbackActive = useSelector(selectIsFallbackActive);
  const reduceMotion = useReducedMotion();

  const state = computeChipState({ connected, fallbackActive });
  const config = STATE_CONFIG[state];

  return (
    <div
      className={clsx(
        "inline-flex items-center gap-2 rounded-full border px-3 py-1 text-[11px] font-semibold tracking-wide",
        config.container,
      )}
      role="status"
      aria-label={config.ariaLabel}
      data-testid="realtime-status-chip"
      data-state={state}
    >
      <span
        aria-hidden
        className={clsx(
          "h-2 w-2 rounded-full",
          config.dot,
          // Pulso sólo cuando "en vivo" Y el user no pidió reduced-motion.
          state === "live" && !reduceMotion && "animate-pulse",
        )}
      />
      <span>{config.label}</span>
    </div>
  );
}

// --- Internals (exported for pure-unit tests) ------------------------------------

export type ChipState = "live" | "polling" | "reconnecting";

export interface ChipStateConfig {
  label: string;
  ariaLabel: string;
  container: string;
  dot: string;
}

/**
 * Pure mapping from the realtime slice shape to one of the 3 chip states. Exported
 * so the mapping can be covered by a plain unit test without pulling in jsdom +
 * @testing-library/react.
 */
export function computeChipState(input: {
  connected: boolean;
  fallbackActive: boolean;
}): ChipState {
  if (input.connected) return "live";
  if (input.fallbackActive) return "polling";
  return "reconnecting";
}

export const STATE_CONFIG: Record<ChipState, ChipStateConfig> = {
  live: {
    label: "en vivo",
    ariaLabel: "Canal en tiempo real conectado",
    container:
      "border-status-success/30 bg-status-success/10 text-status-success",
    dot: "bg-status-success",
  },
  polling: {
    label: "polling",
    ariaLabel:
      "Canal en tiempo real caído; actualizando por polling REST cada 5s",
    container: "border-border-contrast-strong bg-background-sunken text-foreground-muted",
    dot: "border border-primary/70",
  },
  reconnecting: {
    label: "reconectando",
    ariaLabel: "Canal en tiempo real desconectado; reintentando conexión",
    container: "border-status-warning/30 bg-status-warning/10 text-status-warning",
    dot: "bg-status-warning",
  },
};
