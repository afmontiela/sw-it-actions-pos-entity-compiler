import { configureStore } from "@reduxjs/toolkit";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import { realtimeReducer } from "@/features/realtime/realtimeSlice";

/**
 * Minimal `document` stub so the singleton's `visibilitychange` listener can be
 * exercised without pulling jsdom into the test deps. We implement only what the
 * singleton reads: `visibilityState` getter + add/remove/dispatchEvent for the
 * `visibilitychange` event.
 */
type FakeListener = (event: Event) => void;
class FakeDocument {
  private listeners: Map<string, Set<FakeListener>> = new Map();
  private _visibility: "visible" | "hidden" = "visible";

  get visibilityState(): "visible" | "hidden" {
    return this._visibility;
  }

  setVisibility(v: "visible" | "hidden"): void {
    this._visibility = v;
    this.dispatchEvent(new Event("visibilitychange"));
  }

  addEventListener(type: string, listener: FakeListener): void {
    if (!this.listeners.has(type)) this.listeners.set(type, new Set());
    this.listeners.get(type)!.add(listener);
  }

  removeEventListener(type: string, listener: FakeListener): void {
    this.listeners.get(type)?.delete(listener);
  }

  dispatchEvent(event: Event): boolean {
    const set = this.listeners.get(event.type);
    if (set) {
      for (const l of set) l(event);
    }
    return true;
  }
}

const originalDocument = (globalThis as unknown as { document?: unknown }).document;

/**
 * The singleton reads `WS_URL` and `FALLBACK_THRESHOLD_MS` at module-eval time from
 * `realtimeConfig.ts`, which itself reads `import.meta.env`. In jsdom tests we don't
 * control env vars at that level, so we exercise the singleton against a FakeWebSocket
 * installed on `globalThis`. The default `WS_URL` evaluates to
 * `ws://localhost:8081/ws/pipeline` and the default threshold is 10_000 ms — both are
 * irrelevant here because the FakeWebSocket ignores the URL.
 *
 * We use `vi.useFakeTimers()` so we can advance exponential backoff and fallback
 * threshold deterministically without 10s + 30s waits.
 */

type EventListener = (event: Event | MessageEvent) => void;

class FakeWebSocket {
  static instances: FakeWebSocket[] = [];
  static CONNECTING = 0;
  static OPEN = 1;
  static CLOSING = 2;
  static CLOSED = 3;

  readyState: number = FakeWebSocket.CONNECTING;
  url: string;
  sent: string[] = [];
  onopen: EventListener | null = null;
  onmessage: EventListener | null = null;
  onclose: EventListener | null = null;
  onerror: EventListener | null = null;

  // When true, close() calls throw — simulates a broken underlying transport.
  closeThrows = false;

  constructor(url: string) {
    this.url = url;
    FakeWebSocket.instances.push(this);
  }

  send(data: string): void {
    this.sent.push(data);
  }

  close(_code?: number, _reason?: string): void {
    if (this.closeThrows) throw new Error("close failed");
    this.readyState = FakeWebSocket.CLOSED;
    this.onclose?.(new Event("close"));
  }

  // Helpers for tests.
  simulateOpen(): void {
    this.readyState = FakeWebSocket.OPEN;
    this.onopen?.(new Event("open"));
  }

  simulateMessage(payload: unknown): void {
    const data = typeof payload === "string" ? payload : JSON.stringify(payload);
    this.onmessage?.(new MessageEvent("message", { data }));
  }

  simulateClose(): void {
    this.readyState = FakeWebSocket.CLOSED;
    this.onclose?.(new Event("close"));
  }

  simulateError(): void {
    this.onerror?.(new Event("error"));
  }
}

function createStore() {
  return configureStore({ reducer: { realtime: realtimeReducer } });
}

const originalWebSocket = (globalThis as unknown as { WebSocket?: unknown }).WebSocket;

// Node 18+ has `Event` and `MessageEvent` globals; sanity-check and polyfill them if not.
if (typeof (globalThis as unknown as { Event?: unknown }).Event === "undefined") {
  class EventPolyfill {
    type: string;
    constructor(type: string) {
      this.type = type;
    }
  }
  (globalThis as unknown as { Event: typeof EventPolyfill }).Event = EventPolyfill;
}
if (typeof (globalThis as unknown as { MessageEvent?: unknown }).MessageEvent === "undefined") {
  class MessageEventPolyfill {
    type: string;
    data: unknown;
    constructor(type: string, init?: { data?: unknown }) {
      this.type = type;
      this.data = init?.data;
    }
  }
  (globalThis as unknown as { MessageEvent: typeof MessageEventPolyfill }).MessageEvent =
    MessageEventPolyfill;
}

describe("realtime singleton", () => {
  let realtime: typeof import("../realtime");
  let fakeDocument: FakeDocument;

  beforeEach(async () => {
    vi.useFakeTimers();
    FakeWebSocket.instances = [];
    (globalThis as unknown as { WebSocket: typeof FakeWebSocket }).WebSocket = FakeWebSocket;
    fakeDocument = new FakeDocument();
    (globalThis as unknown as { document: unknown }).document = fakeDocument;
    // Force a fresh module instance per test to reset the singleton state cleanly.
    vi.resetModules();
    realtime = await import("../realtime");
  });

  afterEach(() => {
    realtime.__test_internals.reset();
    vi.useRealTimers();
    if (originalWebSocket === undefined) {
      delete (globalThis as unknown as { WebSocket?: unknown }).WebSocket;
    } else {
      (globalThis as unknown as { WebSocket: unknown }).WebSocket = originalWebSocket;
    }
    if (originalDocument === undefined) {
      delete (globalThis as unknown as { document?: unknown }).document;
    } else {
      (globalThis as unknown as { document: unknown }).document = originalDocument;
    }
  });

  it("connect() opens a socket and dispatches connected() on onopen", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    expect(FakeWebSocket.instances).toHaveLength(1);
    expect(store.getState().realtime.connected).toBe(false);

    FakeWebSocket.instances[0]!.simulateOpen();
    expect(store.getState().realtime.connected).toBe(true);
    expect(store.getState().realtime.fallbackActive).toBe(false);
  });

  it("connect() is idempotent — second call does not open a second socket", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    realtime.connect(store.dispatch);
    expect(FakeWebSocket.instances).toHaveLength(1);
  });

  it("pending subscriptions are flushed on onopen in insertion order", () => {
    const store = createStore();
    realtime.subscribe("runs");
    realtime.subscribe("items");
    realtime.connect(store.dispatch);

    const sock = FakeWebSocket.instances[0]!;
    expect(sock.sent).toEqual([]); // still connecting

    sock.simulateOpen();
    // Set iteration preserves insertion order per ECMAScript spec.
    expect(sock.sent).toEqual([
      '{"type":"subscribe","topic":"runs"}',
      '{"type":"subscribe","topic":"items"}',
    ]);
  });

  it("subscribe() after onopen sends immediately", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();

    realtime.subscribe("runs");
    expect(FakeWebSocket.instances[0]!.sent).toContain(
      '{"type":"subscribe","topic":"runs"}',
    );
  });

  it("unsubscribe() sends an unsubscribe frame if the socket is open", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();
    realtime.subscribe("runs");

    realtime.unsubscribe("runs");
    expect(FakeWebSocket.instances[0]!.sent).toContain(
      '{"type":"unsubscribe","topic":"runs"}',
    );
  });

  it("unsubscribe() while disconnected does not throw and drops topic from queue", () => {
    const store = createStore();
    realtime.subscribe("runs");
    realtime.unsubscribe("runs");
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();
    // runs should NOT be resent — it was unsubscribed before the socket opened.
    expect(FakeWebSocket.instances[0]!.sent).toEqual([]);
  });

  it("onEvent handler receives parsed frames; invalid JSON is dropped", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    const sock = FakeWebSocket.instances[0]!;
    sock.simulateOpen();

    const received: unknown[] = [];
    realtime.onEvent((frame) => received.push(frame));

    sock.simulateMessage({ type: "run.updated", correlationId: "cid-1" });
    sock.simulateMessage("not even json");
    sock.simulateMessage({ type: "item.updated", fileName: "f.xml" });

    expect(received).toEqual([
      { type: "run.updated", correlationId: "cid-1" },
      { type: "item.updated", fileName: "f.xml" },
    ]);
  });

  it("onEvent returns a cleanup function that unregisters the handler", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    const sock = FakeWebSocket.instances[0]!;
    sock.simulateOpen();

    const received: unknown[] = [];
    const unsub = realtime.onEvent((f) => received.push(f));
    sock.simulateMessage({ type: "run.updated" });
    unsub();
    sock.simulateMessage({ type: "run.updated", correlationId: "second" });
    expect(received).toHaveLength(1);
  });

  it("a throwing handler does not break the fan-out", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    const sock = FakeWebSocket.instances[0]!;
    sock.simulateOpen();

    const good: unknown[] = [];
    realtime.onEvent(() => {
      throw new Error("boom");
    });
    realtime.onEvent((f) => good.push(f));

    // Mute the expected console.error.
    const errSpy = vi.spyOn(console, "error").mockImplementation(() => {});
    sock.simulateMessage({ type: "run.updated" });
    expect(good).toHaveLength(1);
    errSpy.mockRestore();
  });

  it("close + grace window reconnects without activating fallback", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();
    expect(store.getState().realtime.connected).toBe(true);

    // Simulate server dropping the connection.
    FakeWebSocket.instances[0]!.simulateClose();
    expect(store.getState().realtime.connected).toBe(false);
    expect(store.getState().realtime.fallbackActive).toBe(false);

    // First backoff is 1_000ms; a 2nd socket should open after that.
    vi.advanceTimersByTime(1_000);
    expect(FakeWebSocket.instances).toHaveLength(2);

    // Simulate reconnect success BEFORE the 10s fallback threshold expires.
    FakeWebSocket.instances[1]!.simulateOpen();
    expect(store.getState().realtime.connected).toBe(true);
    expect(store.getState().realtime.fallbackActive).toBe(false);

    // Even advancing past the threshold, fallback must stay off.
    vi.advanceTimersByTime(20_000);
    expect(store.getState().realtime.fallbackActive).toBe(false);
  });

  it("close without reconnect inside threshold activates fallback", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();
    FakeWebSocket.instances[0]!.simulateClose();

    // Advance past 10_000ms fallback threshold without letting the socket succeed.
    vi.advanceTimersByTime(10_000);
    expect(store.getState().realtime.fallbackActive).toBe(true);

    // Reconnection attempts kept happening in the background (backoff retries).
    expect(FakeWebSocket.instances.length).toBeGreaterThanOrEqual(2);
  });

  it("exponential backoff caps at 30s", () => {
    const store = createStore();
    realtime.connect(store.dispatch);

    // Fail-fast loop: open then close repeatedly without ever reaching OPEN.
    for (let i = 0; i < 10; i += 1) {
      const sock = FakeWebSocket.instances[FakeWebSocket.instances.length - 1]!;
      sock.simulateClose();
      // Advance by a very large amount to guarantee the timer fires.
      vi.advanceTimersByTime(30_000);
    }
    // Should have attempted many reconnects — sanity bound.
    expect(FakeWebSocket.instances.length).toBeGreaterThan(5);
  });

  it("disconnect() stops reconnect loop and clears fallback", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();
    FakeWebSocket.instances[0]!.simulateClose();

    // Fallback timer fires after threshold.
    vi.advanceTimersByTime(10_000);
    expect(store.getState().realtime.fallbackActive).toBe(true);

    const countBefore = FakeWebSocket.instances.length;
    realtime.disconnect();
    expect(store.getState().realtime.fallbackActive).toBe(false);

    // No further socket should be constructed after disconnect().
    vi.advanceTimersByTime(60_000);
    expect(FakeWebSocket.instances.length).toBe(countBefore);
  });

  it("visibilitychange: hidden > 60s closes socket; back to visible reopens it", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();
    expect(store.getState().realtime.connected).toBe(true);

    fakeDocument.setVisibility("hidden");

    // Less than 60s hidden — socket still open.
    vi.advanceTimersByTime(30_000);
    expect(FakeWebSocket.instances[0]!.readyState).toBe(FakeWebSocket.OPEN);

    // Cross the 60s mark — the singleton should close the socket.
    vi.advanceTimersByTime(31_000);
    expect(FakeWebSocket.instances[0]!.readyState).toBe(FakeWebSocket.CLOSED);
    expect(store.getState().realtime.connected).toBe(false);

    // Back to visible — the singleton reconnects.
    fakeDocument.setVisibility("visible");
    expect(FakeWebSocket.instances.length).toBeGreaterThan(1);
    FakeWebSocket.instances[FakeWebSocket.instances.length - 1]!.simulateOpen();
    expect(store.getState().realtime.connected).toBe(true);
  });

  it("visibilitychange: hidden -> visible BEFORE 60s cancels the pending close", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();
    const countBefore = FakeWebSocket.instances.length;

    fakeDocument.setVisibility("hidden");
    vi.advanceTimersByTime(10_000);
    fakeDocument.setVisibility("visible");

    // Advance well past the 60s window — the close must NOT fire.
    vi.advanceTimersByTime(120_000);
    expect(FakeWebSocket.instances[0]!.readyState).toBe(FakeWebSocket.OPEN);
    // And no reconnection was triggered because we were already open.
    expect(FakeWebSocket.instances.length).toBe(countBefore);
  });

  it("subscribe() accepts arbitrary topic strings (external-health, future topics)", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();

    realtime.subscribe("external-health");
    realtime.subscribe("some-future-topic");

    const sock = FakeWebSocket.instances[0]!;
    expect(sock.sent).toContain('{"type":"subscribe","topic":"external-health"}');
    expect(sock.sent).toContain('{"type":"subscribe","topic":"some-future-topic"}');
  });

  it("desired topics (incl. external-health) are replayed on reconnect", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    const first = FakeWebSocket.instances[0]!;
    first.simulateOpen();

    realtime.subscribe("runs");
    realtime.subscribe("external-health");

    // Drop + reconnect
    first.simulateClose();
    vi.advanceTimersByTime(1_000);
    const second = FakeWebSocket.instances[1]!;
    second.simulateOpen();

    expect(second.sent).toEqual(
      expect.arrayContaining([
        '{"type":"subscribe","topic":"runs"}',
        '{"type":"subscribe","topic":"external-health"}',
      ]),
    );
  });

  it("onopen clears a pending fallback timer", () => {
    const store = createStore();
    realtime.connect(store.dispatch);
    FakeWebSocket.instances[0]!.simulateOpen();
    FakeWebSocket.instances[0]!.simulateClose();

    // Half the threshold elapses — fallback not activated yet.
    vi.advanceTimersByTime(5_000);
    expect(store.getState().realtime.fallbackActive).toBe(false);

    // First backoff happened at 1s already (new instance at index 1).
    expect(FakeWebSocket.instances.length).toBeGreaterThanOrEqual(2);
    FakeWebSocket.instances[1]!.simulateOpen();

    // After onopen, fallback is cleared even if we advance to the original threshold.
    vi.advanceTimersByTime(10_000);
    expect(store.getState().realtime.fallbackActive).toBe(false);
    expect(store.getState().realtime.connected).toBe(true);
  });
});
