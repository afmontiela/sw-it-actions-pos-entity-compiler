/**
 * Polling helpers. Centraliza la lectura de `VITE_POLLING_INTERVAL_MS` para que
 * los hooks de RTK Query en los componentes consuman el valor normalizado.
 *
 * Reglas:
 *   - Default: 5000 ms.
 *   - 0 (o cualquier valor <= 0) ⇒ polling desactivado.
 *   - Valor no numérico ⇒ cae al default y advierte en consola.
 */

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
