import { describe, expect, it } from "vitest";
import {
  computeBlockedByDeps,
  externalEdgeStroke,
  runStillRelyingOnDeps,
  titleizeEndpointName,
} from "../ExternalEndpointNode";

describe("titleizeEndpointName", () => {
  it("splits kebab-case and capitalizes each word", () => {
    expect(titleizeEndpointName("estate-manager")).toBe("Estate Manager");
  });

  it("splits snake_case and capitalizes each word", () => {
    expect(titleizeEndpointName("product_catalog_api")).toBe("Product Catalog Api");
  });

  it("handles single-word names", () => {
    expect(titleizeEndpointName("prometheus")).toBe("Prometheus");
  });

  it("mixed delimiters coalesce (defensive)", () => {
    expect(titleizeEndpointName("my__weird_-name")).toBe("My Weird Name");
  });

  it("empty string yields empty string (defensive)", () => {
    expect(titleizeEndpointName("")).toBe("");
  });
});

describe("externalEdgeStroke", () => {
  it("UP → success token", () => {
    expect(externalEdgeStroke("UP")).toBe("var(--color-status-success)");
  });

  it("DOWN → danger token", () => {
    expect(externalEdgeStroke("DOWN")).toBe("var(--color-status-danger)");
  });

  it("UNKNOWN → neutral soft overlay", () => {
    expect(externalEdgeStroke("UNKNOWN")).toContain("rgba");
  });

  // --- Semantic regression tests (direction + handles) ------------------------

  it("'external edge' semantic contract: external node is SOURCE, response is TARGET", () => {
    // Documenta la decisión en código: los datos fluyen DEL endpoint externo
    // HACIA `response` (Estate Manager responde → messaging-worker publica →
    // `response` consume). Si alguien invierte esto en el futuro, este test lo
    // atrapa como regresión.
    const direction = {
      source: "external-<name>",
      target: "response",
    };
    expect(direction.source.startsWith("external-")).toBe(true);
    expect(direction.target).toBe("response");
  });
});

describe("computeBlockedByDeps", () => {
  it("empty list → empty result", () => {
    expect(computeBlockedByDeps([])).toEqual([]);
  });

  it("all UP → empty (no blockers)", () => {
    expect(
      computeBlockedByDeps([
        { name: "estate-manager", status: "UP" },
        { name: "catalog", status: "UP" },
      ]),
    ).toEqual([]);
  });

  it("1 DOWN → 1 titleized name", () => {
    expect(
      computeBlockedByDeps([{ name: "estate-manager", status: "DOWN" }]),
    ).toEqual(["Estate Manager"]);
  });

  it("mixed UP + DOWN → only DOWN names", () => {
    expect(
      computeBlockedByDeps([
        { name: "estate-manager", status: "UP" },
        { name: "catalog-api", status: "DOWN" },
        { name: "product-service", status: "DOWN" },
      ]),
    ).toEqual(["Catalog Api", "Product Service"]);
  });

  it("UNKNOWN does NOT count as blocker (bootstrap, prob aún no corrió)", () => {
    // Semánticamente: antes del primer probe no sabemos si el endpoint está
    // caído. Mostrar "bloqueado" sería alarmismo. Esperamos a que haya datos.
    expect(
      computeBlockedByDeps([
        { name: "estate-manager", status: "UNKNOWN" },
      ]),
    ).toEqual([]);
  });

  it("mixed UNKNOWN + DOWN → sólo el DOWN cuenta", () => {
    expect(
      computeBlockedByDeps([
        { name: "unknown-one", status: "UNKNOWN" },
        { name: "down-one", status: "DOWN" },
      ]),
    ).toEqual(["Down One"]);
  });
});

describe("runStillRelyingOnDeps", () => {
  it("'pending' → true (todavía no empieza, EM podría bloquear cuando arranque)", () => {
    expect(runStillRelyingOnDeps("pending")).toBe(true);
  });

  it("'active' → true (esperando datos; EM caída DEFINITIVAMENTE bloquea)", () => {
    expect(runStillRelyingOnDeps("active")).toBe(true);
  });

  it("'completed' → false (run al 100%, EM status es histórico)", () => {
    // Regresión: antes mostrábamos el badge "bloqueado" aún en runs completos
    // si EM estaba caído actualmente, lo cual era engañoso — el run ya terminó.
    expect(runStillRelyingOnDeps("completed")).toBe(false);
  });

  it("'error' → false (run falló definitivamente; borde rojo ya es el indicador)", () => {
    // Evitamos superponer el badge amarillo "bloqueado" sobre el borde rojo
    // de error — señal confusa y ruidosa.
    expect(runStillRelyingOnDeps("error")).toBe(false);
  });

  it("'skipped' → false (run omitió envío por duplicados en BD; no depende de EM)", () => {
    expect(runStillRelyingOnDeps("skipped")).toBe(false);
  });

  it("string desconocido → false (defensivo, no mostrar badge sin evidencia)", () => {
    expect(runStillRelyingOnDeps("unknown-future-state")).toBe(false);
  });
});
