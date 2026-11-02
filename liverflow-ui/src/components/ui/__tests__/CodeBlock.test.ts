import { describe, expect, it } from "vitest";
import { codeBlockClasses } from "@/components/ui/CodeBlock";

// Nota: el `vitest.config.ts` usa `environment: "node"` — no hay React
// Testing Library ni jsdom. Afirmamos sobre la helper pura
// `codeBlockClasses(...)` en vez de montar el componente. Cualquier regresión
// de clase/token Tailwind se detecta aquí.
describe("codeBlockClasses", () => {
  it("incluye tokens semánticos del tema (no hex literales)", () => {
    const out = codeBlockClasses("json", true);
    expect(out).toContain("bg-background-sunken");
    expect(out).toContain("text-foreground");
    expect(out).toContain("border-border-contrast-soft");
    expect(out).toContain("font-mono");
    expect(out).toContain("rounded-xl");
  });

  it("respeta noWrap=true → overflow-x-auto + whitespace-pre", () => {
    const out = codeBlockClasses("xml", true);
    expect(out).toContain("overflow-x-auto");
    expect(out).toContain("whitespace-pre");
    expect(out).not.toContain("whitespace-pre-wrap");
  });

  it("respeta noWrap=false → whitespace-pre-wrap + break-words", () => {
    const out = codeBlockClasses("xml", false);
    expect(out).toContain("whitespace-pre-wrap");
    expect(out).toContain("break-words");
    expect(out).not.toContain("overflow-x-auto");
  });

  it("etiqueta el idioma con una clase code-block-<lang>", () => {
    expect(codeBlockClasses("json", true)).toContain("code-block-json");
    expect(codeBlockClasses("xml", true)).toContain("code-block-xml");
    expect(codeBlockClasses("text", true)).toContain("code-block-text");
  });
});
