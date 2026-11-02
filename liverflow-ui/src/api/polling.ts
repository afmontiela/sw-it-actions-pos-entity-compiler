/**
 * Polling helpers. Centraliza la lectura de `VITE_POLLING_INTERVAL_MS` para que
 * los hooks de RTK Query en los componentes consuman el valor normalizado.
 *
 * Reglas:
 *   - Default: 5000 ms.
 *   - 0 (o cualquier valor <= 0) ⇒ polling desactivado.
 *   - Valor no numérico ⇒ cae al default y advierte en consola.
 *
 * Realtime-aware (change `add-monitor-realtime-websocket`):
 *   - `useRealtimeAwarePollingOptions()` lee el estado del `realtimeSlice` y decide:
 *     • WS conectado ⇒ `pollingInterval: 0` (sin polling; invalidaciones push por WS).
 *     • WS caído, fallback activo (tras window de gracia) ⇒ polling al valor del env var.
 *     • WS caído, dentro de la ventana de gracia ⇒ polling en 0 (todavía no reactivamos).
 */

import { useSelector } from "react-redux";
import {
  selectIsFallbackActive,
  selectIsRealtimeConnected,
} from "@/features/realtime/realtimeSlice";

const DEFAULT_POLLING_MS = 5000;

function parsePollingInterval(raw: string | undefined): number {
  if (raw === undefined || raw === "") return DEFAULT_POLLING_MS;
  const parsed = Number.parseInt(raw, 10);
  if (Number.isNaN(parsed)) {
    // eslint-disable-next-line no-console
    console.warn(
      `[polling] VITE_POLLING_INTERVAL_MS='${raw}' no es numérico; usando default ${DEFAULT_POLLING_MS}ms`,
    );
    return DEFAULT_POLLING_MS;
  }
  if (parsed <= 0) return 0;
  return parsed;
}

export const POLLING_INTERVAL_MS = parsePollingInterval(
  import.meta.env.VITE_POLLING_INTERVAL_MS as string | undefined,
);

/**
 * Para pasar como opción al hook de RTK Query:
 *   useGetRunsQuery(params, pollingOptions())
 *
 * - `pollingInterval: 0` desactiva el polling (RTK Query convention).
 * - `refetchOnFocus: true` + `refetchOnReconnect: true` requieren
 *   `setupListeners(store.dispatch)` en `app/store.ts` (ya cablado).
 *
 * **Legacy, sin realtime awareness**. Las vistas nuevas deberían usar
 * `useRealtimeAwarePollingOptions()` para que WS reemplace el polling cuando
 * esté arriba. Esta función se mantiene para no romper call-sites viejos o para
 * casos donde explícitamente NO querés que WS afecte el refresh (ninguno hoy).
 */
export function pollingOptions() {
  return {
    pollingInterval: POLLING_INTERVAL_MS,
    refetchOnFocus: true,
    refetchOnReconnect: true,
    // RTK Query pausa automáticamente cuando la pestaña queda oculta
    // porque `pollingInterval` sólo dispara mientras hay subscribers activos
    // y, con `refetchOnFocus=true`, re-dispara al volver a enfocar.
    skipPollingIfUnfocused: true,
  };
}

/**
 * Variante realtime-aware para `RunsDashboard` + `RunDetail`. Lee el estado del
 * `realtimeSlice` (compuesto por el singleton WS) y calcula `pollingInterval`
 * dinámicamente:
 *
 *   WS conectado                              ⇒ 0 (sin polling; invalidaciones push vía WS)
 *   WS caído, fallback activo (gracia expiró) ⇒ POLLING_INTERVAL_MS
 *   WS caído, dentro de gracia                ⇒ 0 (todavía no reactivamos polling; damos
 *                                                   chance a reconectar sin degradar visual)
 *
 * El valor retornado es un objeto estable por render — RTK Query no inicia un nuevo
 * polling interval si `pollingInterval` no cambia. Al cambiar de 0 → 5000 RTK Query
 * arranca el ciclo; al cambiar de 5000 → 0 lo detiene. Esto respeta `skipPollingIfUnfocused`
 * aun en modo fallback.
 *
 * **IMPORTANTE**: debe ser un hook (empieza con `use*`) porque consume `useSelector`.
 * Llamalo en el cuerpo del componente, nunca dentro de un callback o condicional.
 */
export function useRealtimeAwarePollingOptions() {
  const connected = useSelector(selectIsRealtimeConnected);
  const fallbackActive = useSelector(selectIsFallbackActive);

  const pollingInterval = computePollingInterval({ connected, fallbackActive });

  return {
    pollingInterval,
    refetchOnFocus: true,
    refetchOnReconnect: true,
    skipPollingIfUnfocused: true,
  };
}

/**
 * Función pura exportada para test del algoritmo sin requerir un Redux store.
 * Ver tabla de verdad en `useRealtimeAwarePollingOptions`.
 */
export function computePollingInterval(input: {
  connected: boolean;
  fallbackActive: boolean;
}): number {
  if (input.connected) return 0;
  if (input.fallbackActive) return POLLING_INTERVAL_MS;
  return 0;
}
