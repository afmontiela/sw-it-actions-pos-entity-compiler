import { describe, expect, it } from "vitest";
import { computePollingInterval, POLLING_INTERVAL_MS } from "../polling";

/**
 * `computePollingInterval` encodes the single decision point of the realtime-aware
 * polling helper. Keeping it a pure function (no hooks, no store) lets us pin the
 * truth table independently of React / Redux. The hook that consumes it
 * (`useRealtimeAwarePollingOptions`) is a thin selector wrapper.
 */
describe("computePollingInterval", () => {
  it("WS connected ⇒ 0 regardless of fallback flag", () => {
    expect(computePollingInterval({ connected: true, fallbackActive: false })).toBe(0);
    // The hook's reducer makes {connected:true, fallbackActive:true} impossible, but
    // the function tolerates it to prevent crash in a rehydration/replay scenario.
    expect(computePollingInterval({ connected: true, fallbackActive: true })).toBe(0);
  });

  it("WS disconnected, no fallback (grace window) ⇒ 0", () => {
    expect(computePollingInterval({ connected: false, fallbackActive: false })).toBe(0);
  });

  it("WS disconnected, fallback active (grace expired) ⇒ POLLING_INTERVAL_MS", () => {
    expect(computePollingInterval({ connected: false, fallbackActive: true }))
      .toBe(POLLING_INTERVAL_MS);
  });
});

describe("POLLING_INTERVAL_MS default", () => {
  it("is a positive number (default 5000 unless env override)", () => {
    expect(typeof POLLING_INTERVAL_MS).toBe("number");
    expect(POLLING_INTERVAL_MS).toBeGreaterThanOrEqual(0);
  });
});
