import { describe, expect, it } from "vitest";
import { formatStatusLabel } from "@/components/ui/Badge";

// Nota: `vitest.config.ts` usa `environment: "node"` — sin React Testing
// Library ni jsdom. Afirmamos sobre la helper pura `formatStatusLabel`, que es
// la que previene el crash de `RunStatusBadge` / `ItemStatusBadge` cuando el
// backend devuelve un status null.
describe("formatStatusLabel", () => {
  it("UPPER_SNAKE_CASE → lower space (regression del render del badge)", () => {
    expect(formatStatusLabel("IN_PROGRESS")).toBe("in progress");
    expect(formatStatusLabel("PARSED_PENDING")).toBe("parsed pending");
  });

  it("una sola palabra queda igual (lowercased)", () => {
    expect(formatStatusLabel("COMPLETED")).toBe("completed");
    expect(formatStatusLabel("STALLED")).toBe("stalled");
  });

  it("underscores múltiples se reemplazan todos (regex global, no primera ocurrencia)", () => {
    // Regresión: la versión previa usaba `.replace("_", " ")` sin flag `g`, así
    // que un hipotético `FOO_BAR_BAZ` quedaba `foo bar_baz`. Con `/_/g` queda bien.
    expect(formatStatusLabel("FOO_BAR_BAZ")).toBe("foo bar baz");
  });

  // --- Defensive null-handling (regresión reportada en runtime) ----------------

  it("null → 'desconocido' (no crashea, label visible)", () => {
    expect(formatStatusLabel(null)).toBe("desconocido");
  });

  it("undefined → 'desconocido'", () => {
    expect(formatStatusLabel(undefined)).toBe("desconocido");
  });

  it("empty string → 'desconocido' (defensivo contra docs legacy que serializan vacío)", () => {
    expect(formatStatusLabel("")).toBe("desconocido");
  });
});
