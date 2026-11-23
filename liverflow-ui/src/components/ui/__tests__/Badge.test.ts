import { describe, expect, it } from "vitest";
import { formatStatusLabel } from "@/components/ui/Badge";

describe("formatStatusLabel", () => {
  it("UPPER_SNAKE_CASE → lower space (regression del render del badge)", () => {
    expect(formatStatusLabel("IN_PROGRESS")).toBe("in progress");
    expect(formatStatusLabel("PARSED_PENDING")).toBe("parsed pending");
    expect(formatStatusLabel("CONTROL_MISMATCH")).toBe("control mismatch");
  });

  it("una sola palabra queda igual (lowercased)", () => {
    expect(formatStatusLabel("COMPLETED")).toBe("completed");
    expect(formatStatusLabel("STALLED")).toBe("stalled");
  });

  it("underscores múltiples se reemplazan todos (regex global, no primera ocurrencia)", () => {
    expect(formatStatusLabel("FOO_BAR_BAZ")).toBe("foo bar baz");
  });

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
