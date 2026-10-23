import { createSlice, type PayloadAction } from "@reduxjs/toolkit";

/**
 * Estado del canal WebSocket observado por el resto de la UI. Lo mantiene el singleton
 * en `src/api/realtime.ts`; los componentes sólo LEEN (no mutan directamente).
 *
 * Transiciones esperadas (sin "connecting" ni "reconnecting" por simplicidad — el UI
 * sólo distingue 3 estados visibles):
 *
 *   fresh page / disconnect →  { connected: false, fallbackActive: false }  "idle / gracia"
 *   onopen                  →  { connected: true,  fallbackActive: false }  "en vivo"
 *   onclose + N ms sin reconectar
 *                           →  { connected: false, fallbackActive: true  }  "polling"
 *   onopen tras close       →  { connected: true,  fallbackActive: false }  "en vivo (recuperado)"
 *
 * La ventana de gracia (donde `connected=false` pero `fallbackActive=false`) permite que
 * una reconexión rápida (< `VITE_REALTIME_FALLBACK_THRESHOLD_MS`) no active el polling
 * ni emita visual de degradación — operador en red flaky no ve parpadeo de estado.
 *
 * Flags DELIBERADAMENTE no mutuamente excluyentes: `connected=true` implica
 * `fallbackActive=false` por diseño (el reducer `connected()` fuerza ambos), pero el
 * tipo no lo codifica para que un bug incidente sea observable en React DevTools (verías
 * `{connected:true, fallbackActive:true}` ⇒ regresión del singleton).
 */
export interface RealtimeState {
  connected: boolean;
  fallbackActive: boolean;
}

const initialState: RealtimeState = {
  connected: false,
  fallbackActive: false,
};

const realtimeSlice = createSlice({
  name: "realtime",
  initialState,
  reducers: {
    /**
     * onopen del WebSocket. Fuerza `fallbackActive=false` al mismo tiempo para cerrar
     * cualquier ventana de polling residual si veníamos de un fallback activo.
     */
    connected(state) {
      state.connected = true;
      state.fallbackActive = false;
    },
    /**
     * onclose/onerror. NO toca `fallbackActive` — la decisión de arrancar el fallback
     * la toma el singleton tras el threshold de gracia (ver `realtime.ts`).
     */
    disconnected(state) {
      state.connected = false;
    },
    /**
     * El singleton llegó al threshold de gracia sin reconectar. Marcar `fallbackActive`
     * sin tocar `connected` (ya debería estar `false`). Los hooks de las vistas afectadas
     * reactivan su polling cuando este flag es `true`.
     */
    fallbackActivated(state) {
      state.fallbackActive = true;
    },
    /**
     * El singleton logró reconectar DENTRO de la ventana de gracia, antes de activar
     * fallback. Garantiza que el estado quede idempotente aun si el singleton llama
     * `fallbackCleared()` sin haber emitido `fallbackActivated()` previamente.
     */
    fallbackCleared(state) {
      state.fallbackActive = false;
    },
    /**
     * Reset total — útil para tests y para un hot-reload que recrea el singleton.
     */
    reset() {
      return { ...initialState };
    },
    /**
     * Setter directo para escenarios de rehidratación (p.ej. tras cambiar `MONITOR_WS_ENABLED`
     * en runtime via feature flag remoto, caso teórico). Normalmente no se usa.
     */
    setState(_state, action: PayloadAction<RealtimeState>) {
      return { ...action.payload };
    },
  },
});

export const {
  connected,
  disconnected,
  fallbackActivated,
  fallbackCleared,
  reset,
  setState,
} = realtimeSlice.actions;

export const realtimeReducer = realtimeSlice.reducer;

// --- Selectors --------------------------------------------------------------------

export const selectRealtime = (state: { realtime: RealtimeState }) =>
  state.realtime;

export const selectIsRealtimeConnected = (state: { realtime: RealtimeState }) =>
  state.realtime.connected;

export const selectIsFallbackActive = (state: { realtime: RealtimeState }) =>
  state.realtime.fallbackActive;
