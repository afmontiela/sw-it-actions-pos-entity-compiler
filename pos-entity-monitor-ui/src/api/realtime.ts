import type { AppDispatch } from "@/app/store";
import {
  connected as connectedAction,
  disconnected as disconnectedAction,
  fallbackActivated,
  fallbackCleared,
} from "@/features/realtime/realtimeSlice";
import { FALLBACK_THRESHOLD_MS, WS_URL } from "./realtimeConfig";

/**
 * Singleton del canal WebSocket al monitor. Vive module-scoped para que:
 *   (a) exista EXACTAMENTE una conexión por tab, aun si varios componentes
 *       montan `useRealtimeInvalidation()` (navegación entre vistas, re-renders).
 *   (b) sobreviva remonts de HMR en dev — una recarga sí la recrea, pero un
 *       re-render de componente no.
 *
 * Protocolo wire: ver `pos-entity-monitor/src/main/java/.../ws/PipelineChangeEvent.java`.
 * Tipos de evento soportados: `run.created`, `run.updated`, `item.updated`,
 * `external-health.snapshot`, `external-health.changed`. El cliente envía JSON de la
 * forma `{"type":"subscribe"|"unsubscribe","topic":"runs"|"items"|"external-health"}`.
 * `subscribe()` acepta cualquier string arbitrario — el backend valida el topic y
 * responde `{"type":"error",...}` si no lo reconoce (sin cerrar la sesión).
 *
 * Reconexión: exponential backoff capado a 30s (1, 2, 4, 8, 16, 30, 30, ...). Entre
 * `onclose` y el próximo `onopen` hay una "ventana de gracia" controlada por
 * `FALLBACK_THRESHOLD_MS`: si en ese plazo logramos reconectar, no activamos el fallback
 * de polling y el user no ve degradación. Si expira, dispatcheamos `fallbackActivated()`
 * y las vistas afectadas reactivan su `pollingInterval` (ver `polling.ts`).
 *
 * `document.visibilitychange`: tras `HIDDEN_CLOSE_MS` escondidos cerramos la conexión
 * (ahorra batería y conexiones ociosas al backend); al volver visible, reconectamos.
 * Mientras está hidden, los hooks de RTK Query ya pausan el polling por su cuenta
 * (`skipPollingIfUnfocused: true`), así que no hay cross-impact.
 */

export type RealtimeEventHandler = (event: PipelineChangeFrame) => void;

/**
 * Shape del frame que viene del backend. Clonado del contrato Java —
 * mantener en sync con `PipelineChangeEvent`, `ExternalHealthChangedEvent` y
 * `ExternalHealthSnapshotEvent` del backend.
 *
 * Las variantes `external-health.*` tienen campos propios (`name`, `status`,
 * `changedAt`, `lastCheckedAt`, `endpoints`). Las dejamos opcionales en el tipo
 * conjunto para evitar `as any` en los sitios que las consumen; el discriminante
 * `type` es el que indica qué campos son relevantes.
 */
export interface PipelineChangeFrame {
  type:
    | "run.created"
    | "run.updated"
    | "item.updated"
    | "external-health.changed"
    | "external-health.snapshot"
    | "error"
    | string;
  correlationId?: string;
  fileName?: string;
  updatedAt?: string;
  // external-health.changed
  name?: string;
  status?: "UP" | "DOWN" | "UNKNOWN";
  changedAt?: string;
  lastCheckedAt?: string;
  // external-health.snapshot
  endpoints?: Array<{
    name: string;
    status: "UP" | "DOWN" | "UNKNOWN";
    lastCheckedAt?: string | null;
    changedAt?: string | null;
  }>;
  message?: string; // sólo para type="error"
}

const BACKOFF_SEQUENCE_MS = [1_000, 2_000, 4_000, 8_000, 16_000, 30_000];
const HIDDEN_CLOSE_MS = 60_000;

type SingletonState = {
  socket: WebSocket | null;
  dispatch: AppDispatch | null;
  /** Topics que el consumer ha pedido suscribir. Se reenvían tras cada (re)conexión. */
  desiredTopics: Set<string>;
  /** Handlers por `event.type`. Un `*` catch-all podría agregarse si crece el protocolo. */
  handlers: Set<RealtimeEventHandler>;
  reconnectAttempt: number;
  reconnectTimer: ReturnType<typeof setTimeout> | null;
  fallbackTimer: ReturnType<typeof setTimeout> | null;
  hiddenTimer: ReturnType<typeof setTimeout> | null;
  visibilityHandler: (() => void) | null;
  /** `true` tras `disconnect()` deliberado — bloquea reconexiones automáticas. */
  stopped: boolean;
};

const state: SingletonState = {
  socket: null,
  dispatch: null,
  desiredTopics: new Set(),
  handlers: new Set(),
  reconnectAttempt: 0,
  reconnectTimer: null,
  fallbackTimer: null,
  hiddenTimer: null,
  visibilityHandler: null,
  stopped: false,
};

// -------------------------------------------------------------------------------------
// Public API
// -------------------------------------------------------------------------------------

/**
 * Inicia (o re-inicia) la conexión al WS. Idempotente — llamar 2 veces es seguro;
 * sólo abre un socket si no hay uno activo.
 *
 * Debe llamarse DESDE un componente React (hook `useRealtimeInvalidation`) para que
 * `dispatch` esté disponible. El singleton guarda el dispatch para usarlo en
 * callbacks asíncronos (onopen/onclose/timers) sin requerir que cada callback lo reciba.
 */
export function connect(dispatch: AppDispatch): void {
  state.dispatch = dispatch;
  state.stopped = false;

  // Si ya hay socket activo (OPEN o CONNECTING), no hacemos nada.
  if (state.socket && (state.socket.readyState === WebSocket.OPEN || state.socket.readyState === WebSocket.CONNECTING)) {
    return;
  }

  attachVisibilityListener();
  openSocket();
}

/**
 * Cierre deliberado — frena reconexiones y limpia la cola de topics. Llamar al
 * unmount del AppShell (teóricamente nunca; en práctica útil para tests).
 */
export function disconnect(): void {
  state.stopped = true;
  clearTimers();
  detachVisibilityListener();
  if (state.socket) {
    const sock = state.socket;
    state.socket = null;
    try {
      sock.close(1000, "client disconnect");
    } catch {
      // best-effort
    }
  }
  if (state.dispatch) {
    state.dispatch(disconnectedAction());
    state.dispatch(fallbackCleared());
  }
}

/**
 * Añade `topic` al conjunto de suscripciones deseadas y, si hay socket abierto,
 * envía el frame `subscribe` ahora. Si no, lo guardamos y se envía automáticamente
 * en el próximo `onopen`.
 */
export function subscribe(topic: string): void {
  state.desiredTopics.add(topic);
  sendSubscribeIfConnected(topic);
}

/**
 * Quita `topic` del conjunto de suscripciones y envía `unsubscribe` si estamos
 * conectados. Si no, simplemente deja de reenviarlo en futuras reconexiones.
 */
export function unsubscribe(topic: string): void {
  state.desiredTopics.delete(topic);
  if (state.socket && state.socket.readyState === WebSocket.OPEN) {
    try {
      state.socket.send(JSON.stringify({ type: "unsubscribe", topic }));
    } catch {
      // best-effort — si el send falla, el onclose siguiente limpia el estado
    }
  }
}

/**
 * Registra un handler que recibirá cada frame entrante. Devuelve una función de
 * cleanup para quitarlo (patrón `removeEventListener`).
 */
export function onEvent(handler: RealtimeEventHandler): () => void {
  state.handlers.add(handler);
  return () => {
    state.handlers.delete(handler);
  };
}

/**
 * Visible SOLAMENTE para tests — permite inspeccionar/forzar el estado interno sin
 * tener que esperar a los timers reales.
 */
export const __test_internals = {
  getState: () => state,
  reset: () => {
    disconnect();
    state.desiredTopics.clear();
    state.handlers.clear();
    state.reconnectAttempt = 0;
    state.dispatch = null;
    state.stopped = false;
  },
  // Permite inyectar un stub de WebSocket por test.
  openSocketNow: openSocket,
};

// -------------------------------------------------------------------------------------
// Internals
// -------------------------------------------------------------------------------------

function openSocket(): void {
  if (state.stopped) return;
  if (typeof WebSocket === "undefined") {
    // SSR / Node sin globalThis.WebSocket — ignorar silenciosamente.
    return;
  }

  let ws: WebSocket;
  try {
    ws = new WebSocket(WS_URL);
  } catch (err) {
    // Constructor sync-throws cuando la URL es inválida; scheduleReconnect igual.
    // eslint-disable-next-line no-console
    console.warn("[realtime] constructor WebSocket lanzó", err);
    scheduleReconnect();
    return;
  }

  state.socket = ws;

  ws.onopen = () => {
    state.reconnectAttempt = 0;
    cancelFallbackTimer();
    if (state.dispatch) {
      state.dispatch(connectedAction());
    }
    // Reenviar todas las subscripciones deseadas.
    for (const topic of state.desiredTopics) {
      sendSubscribe(topic);
    }
  };

  ws.onmessage = (event: MessageEvent) => {
    const raw = typeof event.data === "string" ? event.data : null;
    if (!raw) return;
    let parsed: PipelineChangeFrame;
    try {
      parsed = JSON.parse(raw) as PipelineChangeFrame;
    } catch {
      // eslint-disable-next-line no-console
      console.warn("[realtime] frame no es JSON válido, se ignora:", raw);
      return;
    }
    if (!parsed || typeof parsed !== "object") return;
    // Fanout a todos los handlers registrados — cada uno aplica su propio dispatch.
    for (const handler of state.handlers) {
      try {
        handler(parsed);
      } catch (err) {
        // Nunca romper el loop por un handler buggy.
        // eslint-disable-next-line no-console
        console.error("[realtime] handler lanzó al procesar frame", err);
      }
    }
  };

  ws.onclose = () => {
    if (state.socket === ws) {
      state.socket = null;
    }
    if (state.dispatch) {
      state.dispatch(disconnectedAction());
    }
    if (state.stopped) return;
    scheduleReconnect();
    scheduleFallbackIfIdle();
  };

  ws.onerror = () => {
    // Dejamos que onclose maneje la lógica — algunos navegadores emiten SOLO onerror
    // sin onclose cuando el handshake se rompe antes de establecerse. Forzamos un close.
    try {
      ws.close();
    } catch {
      // best-effort
    }
  };
}

function sendSubscribeIfConnected(topic: string): void {
  if (state.socket && state.socket.readyState === WebSocket.OPEN) {
    sendSubscribe(topic);
  }
}

function sendSubscribe(topic: string): void {
  if (!state.socket) return;
  try {
    state.socket.send(JSON.stringify({ type: "subscribe", topic }));
  } catch (err) {
    // Si el send falla, el onclose siguiente dispara reconexión.
    // eslint-disable-next-line no-console
    console.warn("[realtime] fallo al enviar subscribe", topic, err);
  }
}

function scheduleReconnect(): void {
  if (state.stopped) return;
  if (state.reconnectTimer) return; // ya hay uno programado
  const delay =
    BACKOFF_SEQUENCE_MS[Math.min(state.reconnectAttempt, BACKOFF_SEQUENCE_MS.length - 1)] ??
    BACKOFF_SEQUENCE_MS[BACKOFF_SEQUENCE_MS.length - 1];
  state.reconnectAttempt += 1;
  state.reconnectTimer = setTimeout(() => {
    state.reconnectTimer = null;
    openSocket();
  }, delay);
}

function scheduleFallbackIfIdle(): void {
  if (state.fallbackTimer || state.stopped) return;
  // Si el threshold es 0, activar inmediatamente (sin setTimeout async).
  if (FALLBACK_THRESHOLD_MS <= 0) {
    if (state.dispatch) {
      state.dispatch(fallbackActivated());
    }
    return;
  }
  state.fallbackTimer = setTimeout(() => {
    state.fallbackTimer = null;
    if (state.dispatch) {
      state.dispatch(fallbackActivated());
    }
  }, FALLBACK_THRESHOLD_MS);
}

function cancelFallbackTimer(): void {
  if (state.fallbackTimer) {
    clearTimeout(state.fallbackTimer);
    state.fallbackTimer = null;
  }
  if (state.dispatch) {
    state.dispatch(fallbackCleared());
  }
}

function clearTimers(): void {
  if (state.reconnectTimer) {
    clearTimeout(state.reconnectTimer);
    state.reconnectTimer = null;
  }
  if (state.fallbackTimer) {
    clearTimeout(state.fallbackTimer);
    state.fallbackTimer = null;
  }
  if (state.hiddenTimer) {
    clearTimeout(state.hiddenTimer);
    state.hiddenTimer = null;
  }
}

// --- visibilitychange handling -------------------------------------------------------

function attachVisibilityListener(): void {
  if (typeof document === "undefined") return;
  if (state.visibilityHandler) return;
  const handler = () => {
    if (document.visibilityState === "hidden") {
      // Programar un cierre tras HIDDEN_CLOSE_MS escondidos. Si volvemos antes a visible,
      // cancelamos.
      if (state.hiddenTimer) clearTimeout(state.hiddenTimer);
      state.hiddenTimer = setTimeout(() => {
        state.hiddenTimer = null;
        if (state.socket) {
          try {
            state.socket.close(1000, "hidden tab");
          } catch {
            // best-effort
          }
        }
      }, HIDDEN_CLOSE_MS);
    } else {
      // Volvimos a `visible` — cancelar cierre pendiente y reconectar si estamos abajo.
      if (state.hiddenTimer) {
        clearTimeout(state.hiddenTimer);
        state.hiddenTimer = null;
      }
      if (!state.stopped && (!state.socket || state.socket.readyState !== WebSocket.OPEN)) {
        openSocket();
      }
    }
  };
  document.addEventListener("visibilitychange", handler);
  state.visibilityHandler = handler;
}

function detachVisibilityListener(): void {
  if (typeof document === "undefined") return;
  if (state.visibilityHandler) {
    document.removeEventListener("visibilitychange", state.visibilityHandler);
    state.visibilityHandler = null;
  }
}
