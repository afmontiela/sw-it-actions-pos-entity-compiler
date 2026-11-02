import { clsx } from "clsx";
import { useReducedMotion } from "framer-motion";
import { useSelector } from "react-redux";

import {
  selectExternalEndpointList,
  selectHasReceivedExternalHealthSnapshot,
  type ExternalEndpoint,
} from "@/features/externalHealth/externalHealthSlice";
import {
  selectIsFallbackActive,
  selectIsRealtimeConnected,
} from "@/features/realtime/realtimeSlice";

/**
 * Chip visible en el topbar que resume el estado de los endpoints externos observados
 * (hoy: Estate Manager; mañana cualquier servicio registrado bajo
 * `monitor.external-health.endpoints.*` del backend).
 *
 * El chip es un **espejo pasivo** del slice `externalHealth` — no dispara probes ni
 * polls. El backend publica un snapshot al momento del subscribe + eventos `changed`
 * cuando algo transita. Si no hay snapshot (p.ej. WS caído desde el arranque) el chip
 * se mantiene oculto en vez de mostrar "cargando" indefinidamente.
 *
 * Estados (ver {@link computeChipState} + {@link renderPresentationState}):
 *   - `hidden`      → no se renderiza nada (0 endpoints configurados en backend o
 *                     snapshot todavía sin llegar).
 *   - `single-up`   → "EstateManager: UP" verde.
 *   - `single-down` → "EstateManager: DOWN" rojo con pulso sutil (si no hay
 *                     `prefers-reduced-motion`).
 *   - `single-unknown` → "EstateManager: ?" gris neutral.
 *   - `multi`       → "X/N arriba" (p.ej. "2/3 arriba") con `title` tooltip detallando
 *                     cada endpoint.
 *
 * Cuando el canal WS está caído (`realtimeConnected=false`), el chip queda con
 * opacity 60% + `title` tooltip indicando que la info puede estar desactualizada.
 * El dato que mostramos sigue siendo el ÚLTIMO snapshot recibido — no lo borramos.
 *
 * a11y: `role="status"`, `aria-label` descriptivo, `data-state` para hooks de test.
 */
export function ExternalHealthChip() {
  const endpoints = useSelector(selectExternalEndpointList);
  const hasSnapshot = useSelector(selectHasReceivedExternalHealthSnapshot);
  const connected = useSelector(selectIsRealtimeConnected);
  const fallbackActive = useSelector(selectIsFallbackActive);
  const reduceMotion = useReducedMotion();

  const state = computeChipState({ endpoints, hasSnapshot });
  if (state === "hidden") return null;

  const presentation = renderPresentationState(state, endpoints);
  // WS "en vivo" si está conectado; con fallback activo el chip queda "stale".
  const stale = !connected;
  const stalenessTooltip = stale
    ? ` · canal en tiempo real ${fallbackActive ? "en polling (datos pueden ir hasta 5s desfasados)" : "reconectando"}`
    : "";

  return (
    <div
      className={clsx(
        "inline-flex items-center gap-2 rounded-full border px-3 py-1 text-[11px] font-semibold tracking-wide",
        presentation.container,
        stale && "opacity-60",
      )}
      role="status"
      aria-label={presentation.ariaLabel + stalenessTooltip}
      title={presentation.tooltip + stalenessTooltip}
      data-testid="external-health-chip"
      data-state={state}
    >
      <span
        aria-hidden
        className={clsx(
          "h-2 w-2 rounded-full",
          presentation.dot,
          // Pulso sólo cuando algo está DOWN (urgencia) Y user no pidió reduced-motion.
          (state === "single-down" || (state === "multi" && hasAnyDown(endpoints))) &&
            !reduceMotion &&
            "animate-pulse",
        )}
      />
      <span>{presentation.label}</span>
    </div>
  );
}

// --- Internals (exported for pure-unit tests) ------------------------------------

export type ExternalChipState =
  | "hidden"
  | "single-up"
  | "single-down"
  | "single-unknown"
  | "multi";

/**
 * Mapping puro desde el estado del slice al valor de la enumeración. El renderer
 * (`renderPresentationState`) consume este resultado para construir la UI; separar
 * ambas funciones permite cubrir el mapping con tests unitarios sin jsdom.
 */
export function computeChipState(input: {
  endpoints: ExternalEndpoint[];
  hasSnapshot: boolean;
}): ExternalChipState {
  const { endpoints, hasSnapshot } = input;
  // Sin snapshot aún (p.ej. WS no conectó nunca) → ocultar hasta tener info real.
  if (!hasSnapshot) return "hidden";
  // Backend confirmó 0 endpoints registrados — nada que mostrar.
  if (endpoints.length === 0) return "hidden";
  if (endpoints.length === 1) {
    const only = endpoints[0]!;
    if (only.status === "UP") return "single-up";
    if (only.status === "DOWN") return "single-down";
    return "single-unknown";
  }
  return "multi";
}

export interface ChipPresentation {
  label: string;
  ariaLabel: string;
  tooltip: string;
  container: string;
  dot: string;
}

function hasAnyDown(endpoints: ExternalEndpoint[]): boolean {
  return endpoints.some((e) => e.status === "DOWN");
}

function titleize(name: string): string {
  // "estate-manager" → "Estate Manager".
  return name
    .split(/[-_]+/)
    .map((part) => (part ? part[0]!.toUpperCase() + part.slice(1) : ""))
    .join(" ");
}

function formatSingleTooltip(ep: ExternalEndpoint): string {
  const parts: string[] = [`${titleize(ep.name)}: ${ep.status}`];
  if (ep.changedAt) parts.push(`cambió a este estado: ${ep.changedAt}`);
  if (ep.lastCheckedAt) parts.push(`último probe: ${ep.lastCheckedAt}`);
  return parts.join(" · ");
}

function formatMultiTooltip(endpoints: ExternalEndpoint[]): string {
  return endpoints
    .map((e) => `${titleize(e.name)}: ${e.status}`)
    .join(" · ");
}

/**
 * Deriva la presentación visual + a11y a partir del estado + payload. Exportado
 * para que un test unitario pueda ensamblar el mismo output sin montar el componente.
 */
export function renderPresentationState(
  state: Exclude<ExternalChipState, "hidden">,
  endpoints: ExternalEndpoint[],
): ChipPresentation {
  if (state === "single-up") {
    const ep = endpoints[0]!;
    const label = titleize(ep.name);
    return {
      label: `${label}: UP`,
      ariaLabel: `${label} responde (UP)`,
      tooltip: formatSingleTooltip(ep),
      container: "border-status-success/30 bg-status-success/10 text-status-success",
      dot: "bg-status-success",
    };
  }
  if (state === "single-down") {
    const ep = endpoints[0]!;
    const label = titleize(ep.name);
    const sinceTooltip = ep.changedAt ? ` desde ${ep.changedAt}` : "";
    return {
      label: `${label}: DOWN`,
      ariaLabel: `${label} no responde (DOWN)${sinceTooltip}`,
      tooltip: formatSingleTooltip(ep),
      container: "border-status-danger/30 bg-status-danger/10 text-status-danger",
      dot: "bg-status-danger",
    };
  }
  if (state === "single-unknown") {
    const ep = endpoints[0]!;
    const label = titleize(ep.name);
    return {
      label: `${label}: ?`,
      ariaLabel: `${label} estado desconocido (sin probe aún)`,
      tooltip: formatSingleTooltip(ep),
      container:
        "border-border-contrast-strong bg-background-sunken text-foreground-muted",
      dot: "border border-foreground-muted",
    };
  }
  // state === "multi"
  const up = endpoints.filter((e) => e.status === "UP").length;
  const total = endpoints.length;
  const anyDown = hasAnyDown(endpoints);
  const anyUnknown = endpoints.some((e) => e.status === "UNKNOWN");
  const container = anyDown
    ? "border-status-danger/30 bg-status-danger/10 text-status-danger"
    : anyUnknown
      ? "border-border-contrast-strong bg-background-sunken text-foreground-muted"
      : "border-status-success/30 bg-status-success/10 text-status-success";
  const dot = anyDown
    ? "bg-status-danger"
    : anyUnknown
      ? "border border-foreground-muted"
      : "bg-status-success";
  return {
    label: `${up}/${total} arriba`,
    ariaLabel: `${up} de ${total} endpoints externos arriba`,
    tooltip: formatMultiTooltip(endpoints),
    container,
    dot,
  };
}
