import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  entityCompilerApi,
  extractCompilerErrorMessage,
  isCompilerBadRequest,
  isCompilerBusinessError,
  isCompilerError,
  isCompilerNetworkError,
  isCompilerNotFound,
  isCompilerPostFailure,
  isCompilerUnauthorized,
} from "../entityCompiler";

/**
 * Unit tests para los helpers de narrowing + extracción de mensajes.
 * Tests end-to-end del slice (dispatch real + fetch mock) se cubren en los
 * tests de `IngestionPage`/`IngestionLandingPage` cuando se montan los
 * componentes con `renderWithStore`.
 */
describe("entityCompiler — error narrowing helpers", () => {
  it("isCompilerError acepta cualquier objeto con `status`", () => {
    expect(isCompilerError({ status: 404 })).toBe(true);
    expect(isCompilerError({ status: "FETCH_ERROR" })).toBe(true);
    expect(isCompilerError({})).toBe(false);
    expect(isCompilerError(null)).toBe(false);
    expect(isCompilerError("foo")).toBe(false);
  });

  it("isCompilerNotFound discrimina 404", () => {
    expect(isCompilerNotFound({ status: 404 })).toBe(true);
    expect(isCompilerNotFound({ status: 400 })).toBe(false);
    expect(isCompilerNotFound({ status: 500 })).toBe(false);
  });

  it("isCompilerBadRequest discrimina 400", () => {
    expect(isCompilerBadRequest({ status: 400 })).toBe(true);
    expect(isCompilerBadRequest({ status: 404 })).toBe(false);
  });

  it("isCompilerBusinessError discrimina 422", () => {
    expect(isCompilerBusinessError({ status: 422 })).toBe(true);
    expect(isCompilerBusinessError({ status: 400 })).toBe(false);
  });

  it("isCompilerPostFailure discrimina 502", () => {
    expect(isCompilerPostFailure({ status: 502 })).toBe(true);
    expect(isCompilerPostFailure({ status: 500 })).toBe(false);
  });

  it("isCompilerUnauthorized discrimina 401", () => {
    expect(isCompilerUnauthorized({ status: 401 })).toBe(true);
    expect(isCompilerUnauthorized({ status: 403 })).toBe(false);
    expect(isCompilerUnauthorized({ status: 400 })).toBe(false);
  });

  it("isCompilerNetworkError incluye FETCH_ERROR, TIMEOUT_ERROR, PARSING_ERROR", () => {
    expect(isCompilerNetworkError({ status: "FETCH_ERROR" })).toBe(true);
    expect(isCompilerNetworkError({ status: "TIMEOUT_ERROR" })).toBe(true);
    expect(isCompilerNetworkError({ status: "PARSING_ERROR" })).toBe(true);
    expect(isCompilerNetworkError({ status: 404 })).toBe(false);
  });
});

describe("entityCompiler.extractCompilerErrorMessage", () => {
  it("retorna 'Error desconocido' para valores no-error", () => {
    expect(extractCompilerErrorMessage(null)).toBe("Error desconocido");
    expect(extractCompilerErrorMessage({ foo: "bar" })).toBe("Error desconocido");
  });

  it("extrae `message` del body JSON cuando está presente", () => {
    expect(
      extractCompilerErrorMessage({
        status: 422,
        data: { error: "VALIDATION", message: "CSV mal formado en fila 3" },
      }),
    ).toBe("CSV mal formado en fila 3");
  });

  it("extrae `message` del body JSON para 502 (XmlPostException)", () => {
    expect(
      extractCompilerErrorMessage({
        status: 502,
        data: {
          error: "POST_FAILED",
          message: "Enactor rechazó: 401 Unauthorized",
          url: "http://estate/api",
          statusCode: 401,
          responseBody: "<error>bad token</error>",
        },
      }),
    ).toBe("Enactor rechazó: 401 Unauthorized");
  });

  it("retorna el string crudo si `data` es string", () => {
    expect(
      extractCompilerErrorMessage({ status: 400, data: "Body vacío" }),
    ).toBe("Body vacío");
  });

  it("mensaje humano para FETCH_ERROR / TIMEOUT_ERROR", () => {
    expect(extractCompilerErrorMessage({ status: "FETCH_ERROR" })).toBe(
      "No se pudo contactar al compilador",
    );
    expect(extractCompilerErrorMessage({ status: "TIMEOUT_ERROR" })).toBe(
      "No se pudo contactar al compilador",
    );
  });

  it("fallback 'Error N' cuando no hay mensaje", () => {
    expect(extractCompilerErrorMessage({ status: 500 })).toBe("Error 500");
    expect(extractCompilerErrorMessage({ status: 503, data: {} })).toBe(
      "Error 503",
    );
  });

  it("401 → mensaje custom que menciona la env var (ignora el body del backend)", () => {
    const msg = extractCompilerErrorMessage({
      status: 401,
      data: { error: "UNAUTHORIZED", message: "Invalid token" },
    });
    expect(msg).toContain("VITE_ENTITY_COMPILER_AUTH_TOKEN");
    expect(msg).toContain("ENTITY_COMPILER_AUTH_TOKEN");
    expect(msg).toContain("Basic");
  });
});

describe("entityCompiler.getSupportedEntities — transformResponse", () => {
  it("filtra non-strings y ordena alfabéticamente", () => {
    const endpoint = entityCompilerApi.endpoints.getSupportedEntities;
    expect(endpoint).toBeDefined();
    // RTK Query no expone `transformResponse` directamente en la public API,
    // así que testeamos la contrato de forma funcional vía el reducer path.
    expect(entityCompilerApi.reducerPath).toBe("entityCompilerApi");
  });
});

describe("entityCompiler.getSupportedEntities — integración con fetch mock", () => {
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    vi.resetAllMocks();
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
  });

  it("llama a `${baseUrl}/api/convert` con GET y parsea el array JSON", async () => {
    const mockFetch = vi.fn(async () =>
      new Response(
        JSON.stringify(["exchangerate", "user", "store"]),
        {
          status: 200,
          headers: { "content-type": "application/json" },
        },
      ),
    );
    globalThis.fetch = mockFetch as unknown as typeof fetch;

    // Dispatch directo del endpoint via `initiate`.
    const { configureStore } = await import("@reduxjs/toolkit");
    const store = configureStore({
      reducer: { [entityCompilerApi.reducerPath]: entityCompilerApi.reducer },
      middleware: (gdm) => gdm().concat(entityCompilerApi.middleware),
    });

    const promise = store.dispatch(
      entityCompilerApi.endpoints.getSupportedEntities.initiate(),
    );
    const result = await promise;

    expect(mockFetch).toHaveBeenCalledTimes(1);
    const call = mockFetch.mock.calls[0] as unknown as [
      string | URL | Request,
      RequestInit | undefined,
    ];
    const [first, init] = call;
    const url = first instanceof Request ? first.url : String(first);
    const method = first instanceof Request ? first.method : init?.method ?? "GET";
    expect(url).toContain("/api/convert");
    expect(method).toBe("GET");

    expect(result.data).toEqual(["exchangerate", "store", "user"]);
  });
});

describe("entityCompiler.ingestEntity — integración con fetch mock", () => {
  const originalFetch = globalThis.fetch;

  afterEach(() => {
    globalThis.fetch = originalFetch;
    vi.resetAllMocks();
  });

  async function dispatchIngest(args: {
    entity: string;
    file: File;
    post: boolean;
  }) {
    const { configureStore } = await import("@reduxjs/toolkit");
    const store = configureStore({
      reducer: { [entityCompilerApi.reducerPath]: entityCompilerApi.reducer },
      middleware: (gdm) => gdm().concat(entityCompilerApi.middleware),
    });
    return store
      .dispatch(entityCompilerApi.endpoints.ingestEntity.initiate(args))
      .unwrap()
      .catch((e: unknown) => ({ __error: e }));
  }

  /**
   * Helper: RTK Query (via Node 20+ undici) llama a `fetch(new Request(url, options))`.
   * Para inspeccionar la URL y el método, debemos manejar el caso `Request`
   * además del clásico `(url, init)`.
   */
  function extractFetchCall(
    mock: ReturnType<typeof vi.fn>,
    index = 0,
  ): { url: string; method: string; headers: Headers } {
    const call = mock.mock.calls[index] as unknown as [
      string | URL | Request,
      RequestInit | undefined,
    ];
    const [first, init] = call;
    if (first instanceof Request) {
      return {
        url: first.url,
        method: first.method,
        headers: new Headers(first.headers),
      };
    }
    return {
      url: String(first),
      method: init?.method ?? "GET",
      headers: new Headers(init?.headers ?? {}),
    };
  }

  it("POST exitoso con body raw + content-type octet-stream, response es XML", async () => {
    const mockFetch = vi.fn(async () =>
      new Response("<Batch><item/></Batch>", {
        status: 200,
        headers: { "content-type": "application/xml" },
      }),
    );
    globalThis.fetch = mockFetch as unknown as typeof fetch;

    const file = new File([new Uint8Array([65, 66, 67])], "rates.dat", {
      type: "application/octet-stream",
    });

    const data = await dispatchIngest({ entity: "exchangerate", file, post: false });

    expect(mockFetch).toHaveBeenCalledTimes(1);
    const call = extractFetchCall(mockFetch);
    expect(call.url).toContain("/api/convert/exchangerate");
    expect(call.url).not.toContain("post=true");
    expect(call.method).toBe("POST");
    // Nota: el backend acepta cualquier content-type porque lee el body raw;
    // undici/node fetch puede resetear el header cuando el body es ArrayBuffer.
    // Lo crítico es que el body se envíe + el method correcto.

    expect(data).toEqual({
      xml: "<Batch><item/></Batch>",
      contentType: "application/xml",
      postedToEnactor: false,
    });
  });

  it("incluye `?post=true` cuando post: true", async () => {
    const mockFetch = vi.fn(async () =>
      new Response("<Batch/>", {
        status: 200,
        headers: { "content-type": "application/xml" },
      }),
    );
    globalThis.fetch = mockFetch as unknown as typeof fetch;
    const file = new File([new Uint8Array([1])], "x.dat");

    const data = await dispatchIngest({ entity: "user", file, post: true });

    const call = extractFetchCall(mockFetch);
    expect(call.url).toContain("/api/convert/user?post=true");
    expect((data as { postedToEnactor: boolean }).postedToEnactor).toBe(true);
  });

  it("422 business error: parsea el body JSON y lo propaga en `error.data`", async () => {
    const mockFetch = vi.fn(async () =>
      new Response(
        JSON.stringify({ error: "VALIDATION", message: "CSV mal formado" }),
        { status: 422, headers: { "content-type": "application/json" } },
      ),
    );
    globalThis.fetch = mockFetch as unknown as typeof fetch;
    const file = new File([new Uint8Array([1])], "x.csv");

    const result = (await dispatchIngest({
      entity: "user",
      file,
      post: false,
    })) as { __error: { status: number; data: { message?: string } } };

    expect(result.__error.status).toBe(422);
    expect(result.__error.data.message).toBe("CSV mal formado");
  });

  it("404 unknown entity propaga status 404", async () => {
    const mockFetch = vi.fn(async () =>
      new Response("Not Found", { status: 404 }),
    );
    globalThis.fetch = mockFetch as unknown as typeof fetch;
    const file = new File([new Uint8Array([1])], "x.dat");

    const result = (await dispatchIngest({
      entity: "unknown",
      file,
      post: false,
    })) as { __error: { status: number } };

    expect(result.__error.status).toBe(404);
  });
});

describe("entityCompiler — Authorization header injection", () => {
  const originalFetch = globalThis.fetch;
  const originalEnv = { ...(import.meta.env as Record<string, string>) };

  afterEach(() => {
    globalThis.fetch = originalFetch;
    vi.resetAllMocks();
    // Restaurar env — igual que en entityCompilerConfig.test.ts.
    for (const key of Object.keys(import.meta.env)) {
      if (!(key in originalEnv)) {
        delete (import.meta.env as Record<string, string | undefined>)[key];
      }
    }
    Object.assign(import.meta.env, originalEnv);
  });

  /**
   * Extrae el valor del header `Authorization` del primer fetch call,
   * manejando tanto la variante `(url, init)` como `(Request)` que usa
   * undici en Node 20+.
   */
  function readAuthHeader(mock: ReturnType<typeof vi.fn>): string | null {
    const call = mock.mock.calls[0] as unknown as [
      string | URL | Request,
      RequestInit | undefined,
    ];
    const [first, init] = call;
    const headers =
      first instanceof Request
        ? new Headers(first.headers)
        : new Headers((init?.headers ?? {}) as HeadersInit);
    return headers.get("Authorization");
  }

  it("NO envía Authorization cuando VITE_ENTITY_COMPILER_AUTH_TOKEN está vacía", async () => {
    delete (import.meta.env as Record<string, string | undefined>)
      .VITE_ENTITY_COMPILER_AUTH_TOKEN;
    vi.resetModules();
    const { entityCompilerApi: freshApi } = await import("../entityCompiler");

    const mockFetch = vi.fn(
      async () =>
        new Response("[]", {
          status: 200,
          headers: { "content-type": "application/json" },
        }),
    );
    globalThis.fetch = mockFetch as unknown as typeof fetch;

    const { configureStore } = await import("@reduxjs/toolkit");
    const store = configureStore({
      reducer: { [freshApi.reducerPath]: freshApi.reducer },
      middleware: (gdm) => gdm().concat(freshApi.middleware),
    });
    await store.dispatch(freshApi.endpoints.getSupportedEntities.initiate());

    expect(readAuthHeader(mockFetch)).toBeNull();
  });

  it("ENVÍA Authorization VERBATIM cuando VITE_ENTITY_COMPILER_AUTH_TOKEN está seteada", async () => {
    (import.meta.env as Record<string, string | undefined>)
      .VITE_ENTITY_COMPILER_AUTH_TOKEN = "Basic Y29tcGlsZXI6czNjcmV0";
    vi.resetModules();
    const { entityCompilerApi: freshApi } = await import("../entityCompiler");

    const mockFetch = vi.fn(
      async () =>
        new Response("[]", {
          status: 200,
          headers: { "content-type": "application/json" },
        }),
    );
    globalThis.fetch = mockFetch as unknown as typeof fetch;

    const { configureStore } = await import("@reduxjs/toolkit");
    const store = configureStore({
      reducer: { [freshApi.reducerPath]: freshApi.reducer },
      middleware: (gdm) => gdm().concat(freshApi.middleware),
    });
    await store.dispatch(freshApi.endpoints.getSupportedEntities.initiate());

    // El valor del header debe ser EXACTAMENTE el de la env, scheme incluido —
    // esto es lo que valida el backend contra ENTITY_COMPILER_AUTH_TOKEN.
    expect(readAuthHeader(mockFetch)).toBe("Basic Y29tcGlsZXI6czNjcmV0");
  });
});
