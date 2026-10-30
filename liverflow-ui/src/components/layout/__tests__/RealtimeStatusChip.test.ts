import { describe, expect, it } from "vitest";
import {
  computeChipState,
  STATE_CONFIG,
  type ChipState,
} from "../RealtimeStatusChip";

/**
 * The chip component itself is a thin render shell: it reads from the slice and feeds
 * the pure `computeChipState` + `STATE_CONFIG` to produce a chip. We cover the two
 * primitives here directly to avoid pulling jsdom + @testing-library/react into the
 * module's dev deps.
 */

describe("computeChipState", () => {
  it("connected=true → 'live' regardless of fallback flag", () => {
    expect(computeChipState({ connected: true, fallbackActive: false })).toBe<ChipState>("live");
    expect(computeChipState({ connected: true, fallbackActive: true })).toBe<ChipState>("live");
  });

  it("connected=false, fallbackActive=true → 'polling'", () => {
    expect(computeChipState({ connected: false, fallbackActive: true })).toBe<ChipState>("polling");
  });

  it("connected=false, fallbackActive=false → 'reconnecting' (grace window)", () => {
    expect(computeChipState({ connected: false, fallbackActive: false })).toBe<ChipState>(
      "reconnecting",
    );
  });
});

describe("STATE_CONFIG — contract per state", () => {
  const states: ChipState[] = ["live", "polling", "reconnecting"];

  it.each(states)("'%s' has non-empty label", (s) => {
    expect(STATE_CONFIG[s].label).toBeTruthy();
  });

  it.each(states)("'%s' has an aria-label (a11y)", (s) => {
    expect(STATE_CONFIG[s].ariaLabel).toBeTruthy();
    expect(STATE_CONFIG[s].ariaLabel.length).toBeGreaterThan(5);
  });

  it.each(states)("'%s' has container + dot class strings", (s) => {
    expect(STATE_CONFIG[s].container).toBeTruthy();
    expect(STATE_CONFIG[s].dot).toBeTruthy();
  });

  it("labels are human-readable and short (fit a topbar chip)", () => {
    expect(STATE_CONFIG.live.label).toBe("en vivo");
    expect(STATE_CONFIG.polling.label).toBe("polling");
    expect(STATE_CONFIG.reconnecting.label).toBe("reconectando");
  });

  it("live container uses success tokens (semantic consistency)", () => {
    expect(STATE_CONFIG.live.container).toContain("status-success");
  });

  it("reconnecting container uses warning tokens (semantic consistency)", () => {
    expect(STATE_CONFIG.reconnecting.container).toContain("status-warning");
  });

  it("polling container stays neutral (no success/warning hint — avoid alarmism)", () => {
    expect(STATE_CONFIG.polling.container).not.toContain("status-success");
    expect(STATE_CONFIG.polling.container).not.toContain("status-warning");
    expect(STATE_CONFIG.polling.container).not.toContain("status-danger");
  });
});
