/**
 * Realtime (WebSocket) configuration — centraliza la lectura y validación de las 2 vars
 * de Vite para que el singleton de `realtime.ts` y el helper de polling no dupliquen
 * fallback-and-warn logic. Patrón espejo de `polling.ts`.
 *
 * - `VITE_REALTIME_WS_URL`: URL del endpoint WS. Si está ausente/vacía, se deriva de
 *   `VITE_API_BASE_URL` (default `http://localhost:8081`) traduciendo el esquema
 *   (`http`→`ws`, `https`→`wss`) y añadiendo el path `/ws/pipeline`. Esto cubre el 100%
 *   de los casos de dev local sin requerir que el `.env` liste 2 URLs redundantes.
 * - `VITE_REALTIME_FALLBACK_THRESHOLD_MS`: tras un `onclose`, cuántos ms esperamos antes
 *   de activar polling como fallback. Default 10_000 (10s). Un valor demasiado chico hace
 *   que un hiccup momentáneo de red active polling innecesariamente; demasiado grande
 *   deja al usuario sin actualizaciones durante mucho rato.
 */

const DEFAULT_FALLBACK_THRESHOLD_MS = 10_000;
const DEFAULT_API_BASE_URL = "http://localhost:8081";

/**
 * Deriva la URL del WebSocket desde la URL base del backend REST.
 *
 * - `http://localhost:8081` → `ws://localhost:8081/ws/pipeline`
 * - `https://monitor.example.com` → `wss://monitor.example.com/ws/pipeline`
 * - `http://host:port/subpath/` → `ws://host:port/subpath/ws/pipeline`
 */
export function deriveWsUrlFromApiBase(apiBase: string): string {
  const trimmed = apiBase.replace(/\/$/, "");
  // Replace ONLY the leading scheme; `http://` → `ws://`, `https://` → `wss://`.
  const wsBase = trimmed.replace(/^http:\/\//, "ws://").replace(/^https:\/\//, "wss://");
  return `${wsBase}/ws/pipeline`;
}

function parseExplicitWsUrl(raw: string | undefined): string | null {
  if (raw === undefined || raw.trim() === "") return null;
  const value = raw.trim();
  // Reject obvious mistakes early so the dev gets a clear console message instead of
  // a cryptic WebSocket handshake error.
  if (!/^wss?:\/\//i.test(value)) {
    // eslint-disable-next-line no-console
    console.warn(
      `[realtime] VITE_REALTIME_WS_URL='${raw}' no empieza por ws:// o wss://; se ignora y se derivará de VITE_API_BASE_URL`,
    );
    return null;
  }
  return value;
}

function parseFallbackThreshold(raw: string | undefined): number {
  if (raw === undefined || raw === "") return DEFAULT_FALLBACK_THRESHOLD_MS;
  const parsed = Number.parseInt(raw, 10);
  if (Number.isNaN(parsed)) {
    // eslint-disable-next-line no-console
    console.warn(
      `[realtime] VITE_REALTIME_FALLBACK_THRESHOLD_MS='${raw}' no es numérico; usando default ${DEFAULT_FALLBACK_THRESHOLD_MS}ms`,
    );
    return DEFAULT_FALLBACK_THRESHOLD_MS;
  }
  if (parsed < 0) {
    // Negative value makes no sense; clamp to 0 (immediate fallback).
    // eslint-disable-next-line no-console
    console.warn(
      `[realtime] VITE_REALTIME_FALLBACK_THRESHOLD_MS='${raw}' es negativo; clamped a 0`,
    );
    return 0;
  }
  return parsed;
}

/**
 * Resuelve la URL final a usar por el singleton. Separada en función (en vez de constante
 * module-scoped) para que los tests puedan simular múltiples combinaciones de env sin
 * recargar el módulo.
 */
export function resolveWsUrl(
  explicit: string | undefined,
  apiBase: string | undefined,
): string {
  const explicitUrl = parseExplicitWsUrl(explicit);
  if (explicitUrl) return explicitUrl;
  return deriveWsUrlFromApiBase(apiBase && apiBase !== "" ? apiBase : DEFAULT_API_BASE_URL);
}

// Module-level constants: lazy via function so tests can call directly with mock env.

export const WS_URL = resolveWsUrl(
  import.meta.env.VITE_REALTIME_WS_URL as string | undefined,
  import.meta.env.VITE_API_BASE_URL as string | undefined,
);

export const FALLBACK_THRESHOLD_MS = parseFallbackThreshold(
  import.meta.env.VITE_REALTIME_FALLBACK_THRESHOLD_MS as string | undefined,
);

// Exported for testability.
export const __test_internals = {
  parseExplicitWsUrl,
  parseFallbackThreshold,
};
