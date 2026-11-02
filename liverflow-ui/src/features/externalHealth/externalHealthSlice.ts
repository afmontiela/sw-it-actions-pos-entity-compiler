import { createSlice, type PayloadAction } from "@reduxjs/toolkit";

/**
 * Estado de los endpoints externos observados vía el topic `external-health` del
 * WebSocket. El slice es un espejo pasivo del registry del backend: lo mantiene el hook
 * de suscripción (`useExternalHealthSubscription` en `useRealtimeInvalidation.ts`), los
 * componentes sólo leen.
 *
 * Shape:
 *   `endpoints`: diccionario `name → status` keyed por el identificador del endpoint
 *                del backend. Vacío mientras no hay snapshot aún (p.ej. WS no conectado).
 *   `receivedSnapshot`: `true` desde que llegó el primer `external-health.snapshot`. Útil
 *                para distinguir "aún no recibí nada" vs "backend confirmó 0 endpoints
 *                configurados" — en ambos casos `endpoints` está vacío pero el UI debe
 *                comportarse distinto (chip oculto en el 2º caso, "esperando" en el 1º).
 *
 * Transiciones esperadas:
 *   fresh page                     →  { endpoints: {}, receivedSnapshot: false }
 *   snapshot recibido (vacío)      →  { endpoints: {}, receivedSnapshot: true }
 *   snapshot con 1 endpoint        →  { endpoints: {estate-manager: {...}}, receivedSnapshot: true }
 *   external-health.changed llega  →  { endpoints: {...updated}, receivedSnapshot: true }
 *   WS reconnect → snapshot nuevo  →  reemplaza el diccionario (snapshot es autoritativo)
 */
export type ExternalEndpointStatus = "UP" | "DOWN" | "UNKNOWN";

export interface ExternalEndpoint {
  name: string;
  status: ExternalEndpointStatus;
  lastCheckedAt: string | null;
  changedAt: string | null;
}

export interface ExternalHealthState {
  endpoints: Record<string, ExternalEndpoint>;
  receivedSnapshot: boolean;
}

const initialState: ExternalHealthState = {
  endpoints: {},
  receivedSnapshot: false,
};

const externalHealthSlice = createSlice({
  name: "externalHealth",
  initialState,
  reducers: {
    /**
     * Reemplaza TODO el diccionario con el contenido del snapshot. Marca
     * `receivedSnapshot=true` (idempotente — una reconexión que trae el mismo set igual
     * ejecuta el reemplazo porque los timestamps pueden haber avanzado).
     */
    snapshotReceived(
      state,
      action: PayloadAction<ExternalEndpoint[]>,
    ) {
      state.endpoints = {};
      for (const ep of action.payload) {
        state.endpoints[ep.name] = ep;
      }
      state.receivedSnapshot = true;
    },
    /**
     * Actualiza un único endpoint (frame `external-health.changed`). Si el endpoint no
     * existe en el diccionario (p.ej. snapshot aún no llegó por algún motivo), lo crea.
     */
    statusChanged(state, action: PayloadAction<ExternalEndpoint>) {
      state.endpoints[action.payload.name] = action.payload;
    },
    /**
     * Reset total — útil para tests y para un hot-reload que recrea el singleton.
     */
    reset() {
      return { ...initialState };
    },
  },
});

export const {
  snapshotReceived,
  statusChanged,
  reset,
} = externalHealthSlice.actions;

export const externalHealthReducer = externalHealthSlice.reducer;

// --- Selectors --------------------------------------------------------------------

export const selectExternalHealth = (state: {
  externalHealth: ExternalHealthState;
}) => state.externalHealth;

export const selectExternalEndpoints = (state: {
  externalHealth: ExternalHealthState;
}) => state.externalHealth.endpoints;

export const selectExternalEndpointList = (state: {
  externalHealth: ExternalHealthState;
}) =>
  Object.values(state.externalHealth.endpoints).sort((a, b) =>
    a.name.localeCompare(b.name),
  );

export const selectHasReceivedExternalHealthSnapshot = (state: {
  externalHealth: ExternalHealthState;
}) => state.externalHealth.receivedSnapshot;
