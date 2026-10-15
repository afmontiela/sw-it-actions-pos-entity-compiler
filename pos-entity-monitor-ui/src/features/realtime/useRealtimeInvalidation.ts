import { useEffect } from "react";
import { useDispatch } from "react-redux";

import { apiSlice } from "@/api/apiSlice";
import {
  connect,
  onEvent,
  subscribe,
  unsubscribe,
  type PipelineChangeFrame,
} from "@/api/realtime";
import type { AppDispatch } from "@/app/store";
import {
  snapshotReceived,
  statusChanged,
  type ExternalEndpoint,
} from "@/features/externalHealth/externalHealthSlice";

/**
 * Hook de wire-up — monta UNA sola vez en el componente que vive durante toda la sesión
 * (hoy: `AppShell`). Hace tres cosas:
 *
 *   1. Abre el singleton WebSocket (`realtime.connect`) y lo suscribe a los topics
 *      `runs` + `items`. Como el singleton es idempotente, remontar el hook (p.ej. por
 *      HMR o cambio de ruta que recrea el shell) no abre múltiples conexiones.
 *   2. Registra un handler que, por cada frame recibido, dispara `apiSlice.util.invalidateTags(...)`
 *      con los tags correspondientes. RTK Query entonces re-fetchea sólo los endpoints
 *      que proveen esos tags — ninguna vista necesita saber del WS.
 *   3. En cleanup (unmount), desuscribe los topics y cierra el socket. En práctica
 *      `AppShell` no se desmonta en vida normal de la UI; el cleanup existe para HMR
 *      y para tests.
 *
 * **Mapping de eventos → invalidaciones** (sync con `pos-entity-monitor-ui` spec):
 *   run.created   ⇒ [{Run,LIST}]                        — un run nuevo apareció; el dashboard
 *                                                          lo recibe en el próximo refetch.
 *   run.updated   ⇒ [{Run,LIST}, {Run,correlationId}]   — tabla + detalle del run afectado.
 *   item.updated  ⇒ [{RunItems,correlationId}, {Item,fileName}]
 *                                                        — tabla de items del run + detalle
 *                                                          del item afectado. No invalidamos
 *                                                          {Run,LIST} aquí porque los counters
 *                                                          cambian via `run.updated` que ya
 *                                                          emite el backend tras incrementRunCounter.
 *
 * **DELIBERADO**: `item.updated` no invalida `{Run,correlationId}` del run padre. El backend
 * emite un `run.updated` separado tras incrementar los counters del run — invalidar aquí
 * duplicaría refetches. Si en el futuro el backend cambia el patrón y deja de emitir el
 * `run.updated` acompañante, hay que añadir `{Run, id: correlationId}` a este mapping.
 */
export function useRealtimeInvalidation(): void {
  const dispatch = useDispatch<AppDispatch>();

  useEffect(() => {
    connect(dispatch);
    subscribe("runs");
    subscribe("items");
    subscribe("external-health");

    const unregister = onEvent((frame: PipelineChangeFrame) => {
      dispatchInvalidationsFor(frame, dispatch);
    });

    return () => {
      unregister();
      unsubscribe("runs");
      unsubscribe("items");
      unsubscribe("external-health");
      // No llamamos `disconnect()` en cleanup — el singleton vive para toda la sesión.
      // Si en el futuro el consumer quisiera cerrarlo deliberadamente (p.ej. en logout),
      // añadir aquí un flag o un hook paralelo.
    };
    // We don't include `dispatch` in deps even though lint wants it: it's stable per store.
    // Including it is harmless but would make the dep array noisier for the single-shot
    // mount pattern this hook represents.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
}

/**
 * Expuesto fuera del hook sólo para testear el mapping sin montar un árbol React.
 * Mantener en sync con el bloque de documentación de arriba.
 */
export function dispatchInvalidationsFor(
  frame: PipelineChangeFrame,
  dispatch: AppDispatch,
): void {
  switch (frame.type) {
    case "run.created":
      dispatch(apiSlice.util.invalidateTags([{ type: "Run", id: "LIST" }]));
      return;
    case "run.updated":
      if (!frame.correlationId) {
        dispatch(apiSlice.util.invalidateTags([{ type: "Run", id: "LIST" }]));
        return;
      }
      dispatch(
        apiSlice.util.invalidateTags([
          { type: "Run", id: "LIST" },
          { type: "Run", id: frame.correlationId },
        ]),
      );
      return;
    case "item.updated":
      if (!frame.fileName) return; // malformed — ignore
      if (frame.correlationId) {
        dispatch(
          apiSlice.util.invalidateTags([
            { type: "RunItems", id: frame.correlationId },
            { type: "Item", id: frame.fileName },
          ]),
        );
      } else {
        dispatch(
          apiSlice.util.invalidateTags([{ type: "Item", id: frame.fileName }]),
        );
      }
      return;
    case "external-health.snapshot":
      // No invalidation of RTK Query tags — this feed is served via the slice, not REST.
      if (!Array.isArray(frame.endpoints)) {
        // eslint-disable-next-line no-console
        console.warn("[realtime] external-health.snapshot missing endpoints array");
        return;
      }
      {
        const endpoints: ExternalEndpoint[] = frame.endpoints.map((e) => ({
          name: e.name,
          status: e.status ?? "UNKNOWN",
          lastCheckedAt: e.lastCheckedAt ?? null,
          changedAt: e.changedAt ?? null,
        }));
        dispatch(snapshotReceived(endpoints));
      }
      return;
    case "external-health.changed":
      if (!frame.name || !frame.status) {
        // eslint-disable-next-line no-console
        console.warn("[realtime] external-health.changed missing name/status; ignored");
        return;
      }
      dispatch(
        statusChanged({
          name: frame.name,
          status: frame.status,
          lastCheckedAt: frame.lastCheckedAt ?? null,
          changedAt: frame.changedAt ?? null,
        }),
      );
      return;
    case "error":
      // Server-side protocol error (unknown topic etc.). Nothing to invalidate.
      // eslint-disable-next-line no-console
      console.warn("[realtime] server error frame:", frame.message);
      return;
    default:
      // Unknown type — forward-compat: just log and skip.
      // eslint-disable-next-line no-console
      console.warn("[realtime] frame de tipo desconocido, se ignora:", frame.type);
  }
}
