import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

/**
 * `entityCompilerConfig` lee `import.meta.env.VITE_ENTITY_COMPILER_URL` al
 * módulo-load. Como el módulo captura el valor en una constante top-level,
 * cada test que verifica distintos escenarios debe re-importar el módulo
 * tras mutar `import.meta.env`. Vitest soporta `vi.resetModules()` para
 * esto.
 */
describe("entityCompilerConfig.getEntityCompilerBaseUrl", () => {
  const originalEnv = { ...(import.meta.env as Record<string, string>) };

  beforeEach(() => {
    vi.resetModules();
  });

  afterEach(() => {
    // Restaurar los valores originales para no contaminar otros tests.
    for (const key of Object.keys(import.meta.env)) {
      if (!(key in originalEnv)) {
        delete (import.meta.env as Record<string, string | undefined>)[key];
      }
    }
    Object.assign(import.meta.env, originalEnv);
  });

  it("default = http://localhost:8080 cuando VITE_ENTITY_COMPILER_URL no está seteada", async () => {
    delete (import.meta.env as Record<string, string | undefined>)
      .VITE_ENTITY_COMPILER_URL;
    const mod = await import("../entityCompilerConfig");
    expect(mod.getEntityCompilerBaseUrl()).toBe("http://localhost:8080");
    expect(mod.ENTITY_COMPILER_API_ROOT).toBe("http://localhost:8080/api/convert");
  });

  it("usa el valor de VITE_ENTITY_COMPILER_URL cuando está presente", async () => {
    (import.meta.env as Record<string, string | undefined>).VITE_ENTITY_COMPILER_URL =
      "https://compiler.prod.liverpool.com.mx";
    const mod = await import("../entityCompilerConfig");
    expect(mod.getEntityCompilerBaseUrl()).toBe(
      "https://compiler.prod.liverpool.com.mx",
    );
    expect(mod.ENTITY_COMPILER_API_ROOT).toBe(
      "https://compiler.prod.liverpool.com.mx/api/convert",
    );
  });

  it("strips trailing slash", async () => {
    (import.meta.env as Record<string, string | undefined>).VITE_ENTITY_COMPILER_URL =
      "http://localhost:8080/";
    const mod = await import("../entityCompilerConfig");
    expect(mod.getEntityCompilerBaseUrl()).toBe("http://localhost:8080");
  });

  it("fallback al default cuando la env var es string vacío/whitespace", async () => {
    (import.meta.env as Record<string, string | undefined>).VITE_ENTITY_COMPILER_URL =
      "   ";
    const mod = await import("../entityCompilerConfig");
    expect(mod.getEntityCompilerBaseUrl()).toBe("http://localhost:8080");
  });
});

describe("entityCompilerConfig.getEntityCompilerAuthToken", () => {
  const originalEnv = { ...(import.meta.env as Record<string, string>) };

  beforeEach(() => {
    vi.resetModules();
  });

  afterEach(() => {
    for (const key of Object.keys(import.meta.env)) {
      if (!(key in originalEnv)) {
        delete (import.meta.env as Record<string, string | undefined>)[key];
      }
    }
    Object.assign(import.meta.env, originalEnv);
  });

  it("retorna null cuando VITE_ENTITY_COMPILER_AUTH_TOKEN no está seteada (auth off)", async () => {
    delete (import.meta.env as Record<string, string | undefined>)
      .VITE_ENTITY_COMPILER_AUTH_TOKEN;
    const mod = await import("../entityCompilerConfig");
    expect(mod.getEntityCompilerAuthToken()).toBeNull();
  });

  it("retorna null para string vacío/whitespace", async () => {
    (import.meta.env as Record<string, string | undefined>)
      .VITE_ENTITY_COMPILER_AUTH_TOKEN = "   ";
    const mod = await import("../entityCompilerConfig");
    expect(mod.getEntityCompilerAuthToken()).toBeNull();
  });

  it("retorna el valor trimmed cuando VITE_ENTITY_COMPILER_AUTH_TOKEN está presente", async () => {
    (import.meta.env as Record<string, string | undefined>)
      .VITE_ENTITY_COMPILER_AUTH_TOKEN = "  Basic Y29tcGlsZXI6czNjcmV0  ";
    const mod = await import("../entityCompilerConfig");
    expect(mod.getEntityCompilerAuthToken()).toBe("Basic Y29tcGlsZXI6czNjcmV0");
  });

  it("respeta el prefix 'Basic ' incluido en el valor (contrato: valor completo del header)", async () => {
    (import.meta.env as Record<string, string | undefined>)
      .VITE_ENTITY_COMPILER_AUTH_TOKEN = "Basic abc";
    const mod = await import("../entityCompilerConfig");
    // El token NO se re-encodea ni se le añade "Basic " — se asume que la env
    // ya trae el valor completo, igual que lo valida el backend.
    expect(mod.getEntityCompilerAuthToken()).toBe("Basic abc");
  });
});
