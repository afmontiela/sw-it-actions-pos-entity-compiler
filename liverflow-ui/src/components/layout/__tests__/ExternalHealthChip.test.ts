import { describe, expect, it } from "vitest";

import type { ExternalEndpoint } from "@/features/externalHealth/externalHealthSlice";
import {
  computeChipState,
  renderPresentationState,
  type ExternalChipState,
} from "../ExternalHealthChip";

function ep(
  name: string,
  status: ExternalEndpoint["status"],
  extra?: Partial<ExternalEndpoint>,
): ExternalEndpoint {
  return {
    name,
    status,
    lastCheckedAt: extra?.lastCheckedAt ?? null,
    changedAt: extra?.changedAt ?? null,
  };
}

describe("computeChipState", () => {
  it("no snapshot received yet → 'hidden'", () => {
    expect(
      computeChipState({ endpoints: [], hasSnapshot: false }),
    ).toBe<ExternalChipState>("hidden");
    expect(
      computeChipState({
        endpoints: [ep("estate-manager", "UP")],
        hasSnapshot: false,
      }),
    ).toBe<ExternalChipState>("hidden");
  });

  it("snapshot with 0 endpoints → 'hidden' (backend confirmed zero)", () => {
    expect(
      computeChipState({ endpoints: [], hasSnapshot: true }),
    ).toBe<ExternalChipState>("hidden");
  });

  it("1 UP endpoint → 'single-up'", () => {
    expect(
      computeChipState({ endpoints: [ep("estate-manager", "UP")], hasSnapshot: true }),
    ).toBe<ExternalChipState>("single-up");
  });

  it("1 DOWN endpoint → 'single-down'", () => {
    expect(
      computeChipState({ endpoints: [ep("estate-manager", "DOWN")], hasSnapshot: true }),
    ).toBe<ExternalChipState>("single-down");
  });

  it("1 UNKNOWN endpoint → 'single-unknown'", () => {
    expect(
      computeChipState({
        endpoints: [ep("estate-manager", "UNKNOWN")],
        hasSnapshot: true,
      }),
    ).toBe<ExternalChipState>("single-unknown");
  });

  it("N > 1 endpoints → 'multi'", () => {
    expect(
      computeChipState({
        endpoints: [ep("alpha", "UP"), ep("beta", "DOWN")],
        hasSnapshot: true,
      }),
    ).toBe<ExternalChipState>("multi");
  });
});

describe("renderPresentationState — single-up", () => {
  const presentation = renderPresentationState("single-up", [
    ep("estate-manager", "UP", {
      lastCheckedAt: "2026-10-15T10:00:00Z",
      changedAt: "2026-10-15T09:30:00Z",
    }),
  ]);

  it("label is 'Estate Manager: UP' (titleized name)", () => {
    expect(presentation.label).toBe("Estate Manager: UP");
  });

  it("uses success tokens", () => {
    expect(presentation.container).toContain("status-success");
    expect(presentation.dot).toContain("status-success");
  });

  it("ariaLabel describes the state", () => {
    expect(presentation.ariaLabel).toContain("Estate Manager");
    expect(presentation.ariaLabel).toContain("UP");
  });

  it("tooltip includes both timestamps", () => {
    expect(presentation.tooltip).toContain("2026-10-15T10:00:00Z");
    expect(presentation.tooltip).toContain("2026-10-15T09:30:00Z");
  });
});

describe("renderPresentationState — single-down", () => {
  const presentation = renderPresentationState("single-down", [
    ep("estate-manager", "DOWN", { changedAt: "2026-10-15T10:05:00Z" }),
  ]);

  it("label uses DOWN wording", () => {
    expect(presentation.label).toBe("Estate Manager: DOWN");
  });

  it("uses danger tokens", () => {
    expect(presentation.container).toContain("status-danger");
    expect(presentation.dot).toContain("status-danger");
  });

  it("ariaLabel includes 'desde' + changedAt when present", () => {
    expect(presentation.ariaLabel).toContain("desde 2026-10-15T10:05:00Z");
  });
});

describe("renderPresentationState — single-unknown", () => {
  const presentation = renderPresentationState("single-unknown", [
    ep("estate-manager", "UNKNOWN"),
  ]);

  it("label uses '?' marker", () => {
    expect(presentation.label).toBe("Estate Manager: ?");
  });

  it("uses neutral background (no alarmism, no success)", () => {
    expect(presentation.container).not.toContain("status-success");
    expect(presentation.container).not.toContain("status-danger");
    expect(presentation.container).toContain("background-sunken");
  });
});

describe("renderPresentationState — multi", () => {
  it("all UP → success tokens, 'N/N arriba'", () => {
    const p = renderPresentationState("multi", [
      ep("alpha", "UP"),
      ep("beta", "UP"),
    ]);
    expect(p.label).toBe("2/2 arriba");
    expect(p.container).toContain("status-success");
  });

  it("any DOWN → danger tokens (urgencia prioritaria)", () => {
    const p = renderPresentationState("multi", [
      ep("alpha", "UP"),
      ep("beta", "DOWN"),
    ]);
    expect(p.label).toBe("1/2 arriba");
    expect(p.container).toContain("status-danger");
  });

  it("mixed UP + UNKNOWN (no DOWN) → neutral tokens", () => {
    const p = renderPresentationState("multi", [
      ep("alpha", "UP"),
      ep("beta", "UNKNOWN"),
    ]);
    expect(p.container).toContain("background-sunken");
    expect(p.container).not.toContain("status-success");
  });

  it("tooltip lists every endpoint", () => {
    const p = renderPresentationState("multi", [
      ep("alpha", "UP"),
      ep("beta", "DOWN"),
    ]);
    expect(p.tooltip).toContain("Alpha: UP");
    expect(p.tooltip).toContain("Beta: DOWN");
  });
});
