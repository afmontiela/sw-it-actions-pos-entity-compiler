import { configureStore } from "@reduxjs/toolkit";
import { describe, expect, it } from "vitest";
import {
  connected,
  disconnected,
  fallbackActivated,
  fallbackCleared,
  realtimeReducer,
  reset,
  selectIsFallbackActive,
  selectIsRealtimeConnected,
  selectRealtime,
  setState,
} from "../realtimeSlice";

function createStore() {
  return configureStore({ reducer: { realtime: realtimeReducer } });
}

describe("realtimeSlice", () => {
  it("initial state is disconnected without fallback", () => {
    const store = createStore();
    expect(selectRealtime(store.getState())).toEqual({
      connected: false,
      fallbackActive: false,
    });
  });

  it("connected() sets connected=true and clears fallback", () => {
    const store = createStore();
    store.dispatch(fallbackActivated());
    expect(selectIsFallbackActive(store.getState())).toBe(true);

    store.dispatch(connected());
    expect(selectIsRealtimeConnected(store.getState())).toBe(true);
    expect(selectIsFallbackActive(store.getState())).toBe(false);
  });

  it("disconnected() flips connected=false but preserves fallback flag", () => {
    const store = createStore();
    store.dispatch(connected());
    expect(selectIsRealtimeConnected(store.getState())).toBe(true);

    store.dispatch(disconnected());
    expect(selectIsRealtimeConnected(store.getState())).toBe(false);
    expect(selectIsFallbackActive(store.getState())).toBe(false);

    // Simulate the singleton reaching the grace threshold and activating fallback.
    store.dispatch(fallbackActivated());
    expect(selectIsFallbackActive(store.getState())).toBe(true);

    // A subsequent disconnected() must NOT clear fallback — the UI should keep polling.
    store.dispatch(disconnected());
    expect(selectIsFallbackActive(store.getState())).toBe(true);
  });

  it("fallbackActivated() → fallbackCleared() returns to idle polling-off", () => {
    const store = createStore();
    store.dispatch(fallbackActivated());
    expect(selectIsFallbackActive(store.getState())).toBe(true);

    store.dispatch(fallbackCleared());
    expect(selectIsFallbackActive(store.getState())).toBe(false);
  });

  it("fallbackCleared() without prior activate is a safe no-op (idempotent)", () => {
    const store = createStore();
    expect(selectIsFallbackActive(store.getState())).toBe(false);

    store.dispatch(fallbackCleared());
    expect(selectIsFallbackActive(store.getState())).toBe(false);
  });

  it("reset() restores initial state", () => {
    const store = createStore();
    store.dispatch(connected());
    store.dispatch(fallbackActivated());

    store.dispatch(reset());
    expect(selectRealtime(store.getState())).toEqual({
      connected: false,
      fallbackActive: false,
    });
  });

  it("setState() replaces the state as-is for rehydration scenarios", () => {
    const store = createStore();
    store.dispatch(setState({ connected: true, fallbackActive: true }));
    // Intentionally a state the normal reducers would never produce — proves setState
    // doesn't coerce. The UI should treat the combination as a bug surface.
    expect(selectRealtime(store.getState())).toEqual({
      connected: true,
      fallbackActive: true,
    });
  });

  it("connected() → disconnected() → connected() flows cleanly", () => {
    const store = createStore();
    store.dispatch(connected());
    store.dispatch(fallbackActivated());
    store.dispatch(disconnected());
    expect(selectRealtime(store.getState())).toEqual({
      connected: false,
      fallbackActive: true,
    });

    store.dispatch(connected());
    expect(selectRealtime(store.getState())).toEqual({
      connected: true,
      fallbackActive: false,
    });
  });
});
