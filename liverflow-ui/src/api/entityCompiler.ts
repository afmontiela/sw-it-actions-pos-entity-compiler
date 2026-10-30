import { createApi, fetchBaseQuery } from "@reduxjs/toolkit/query/react";
import type {
  BaseQueryFn,
  FetchArgs,
  FetchBaseQueryError,
} from "@reduxjs/toolkit/query";
import {
  getEntityCompilerAuthToken,
  getEntityCompilerBaseUrl,
} from "./entityCompilerConfig";

/**
 * Error shape devuelto por el entity-compiler cuando una conversión falla.
 * El backend expone 2 formatos:
 *   - 422 (business error): {@code {error, message}} con mensaje humano.
 *   - 502 (XmlPostException): {@code {error, message, url, statusCode, responseBody, cause, detail}}.
 *   - 400/404: Spring default `{timestamp, status, error, message, path}`.
 *   - 500: shape variable; capturamos el raw.
 *
 * Normalizamos todo al shape amplio y los helpers filtran por `statusCode`.
 */
export interface EntityCompilerErrorBody {
  error?: string;
  message?: string;
  url?: string;
  statusCode?: number;
  responseBody?: string;
  cause?: string;
  detail?: string;
  // Spring defaults
  timestamp?: string;
  status?: number;
  path?: string;
}

export interface IngestEntityArgs {
  entity: string;
  file: File;
  post: boolean;
}

export interface IngestEntitySuccess {
  xml: string;
  contentType: string;
  postedToEnactor: boolean;
}

/**
 * BaseQuery custom que:
 *   - En GET `/api/convert` → retorna el array JSON de entidades.
 *   - En POST `/api/convert/{entity}` → envía ArrayBuffer del File + lee
 *     respuesta como texto (XML en caso 200, JSON en caso 4xx/5xx) + decide
 *     success vs. error según el status.
 *
 * Usamos un BaseQuery wrapper (en vez de dos endpoints independientes) para
 * que RTK Query maneje caché e invalidación uniformemente.
 */
const rawBase = fetchBaseQuery({
  baseUrl: `${getEntityCompilerBaseUrl()}/api/convert`,
  // Inyecta el header Authorization (si hay token configurado) en TODA request
  // al compiler — GET /api/convert, POST /api/convert/{entity}, etc. Se evalúa
  // en cada request (no sólo al cargar el módulo) por si en el futuro queremos
  // rotar el token sin reload de la página.
  prepareHeaders: (headers) => {
    const token = getEntityCompilerAuthToken();
    if (token) {
      headers.set("Authorization", token);
    }
    return headers;
  },
});

const customBaseQuery: BaseQueryFn<
  FetchArgs | string,
  unknown,
  FetchBaseQueryError
> = async (args, api, extra) => {
  return rawBase(args, api, extra);
};

export const entityCompilerApi = createApi({
  reducerPath: "entityCompilerApi",
  baseQuery: customBaseQuery,
  tagTypes: ["Entities"],
  endpoints: (builder) => ({
    /**
     * Lista dinámica de entidades soportadas por el compiler. El backend
     * devuelve un `Set<String>` que Jackson serializa como JSON array.
     */
    getSupportedEntities: builder.query<string[], void>({
      query: () => "",
      transformResponse: (raw: unknown): string[] => {
        if (Array.isArray(raw)) {
          return raw.filter((s): s is string => typeof s === "string").sort();
        }
        return [];
      },
      providesTags: [{ type: "Entities", id: "LIST" }],
    }),

    /**
     * POST a `/api/convert/{entity}?post={bool}`. El body es el raw del
     * archivo (CSV/DAT/TXT) enviado como `application/octet-stream`
     * (el backend acepta cualquier content-type porque lee el body raw).
     *
     * Response esperada:
     *   - 200 → `application/xml` con el XML generado (y si post=true, ya posteado al Enactor).
     *   - 400 → body vacío.
     *   - 404 → entidad desconocida.
     *   - 422 → fallo de parsing/validación (InvalidUserDataException/InvalidCsvFileException).
     *   - 502 → fallo al postear al Estate Manager.
     */
    ingestEntity: builder.mutation<IngestEntitySuccess, IngestEntityArgs>({
      queryFn: async ({ entity, file, post }, _api, _extra, baseQuery) => {
        const buffer = await file.arrayBuffer();
        const url = `/${encodeURIComponent(entity)}${post ? "?post=true" : ""}`;
        const result = await baseQuery({
          url,
          method: "POST",
          body: buffer,
          headers: {
            "Content-Type": "application/octet-stream",
          },
          responseHandler: (response) => response.text(),
        });

        if (result.error) {
          // Si vino como texto JSON, parseamos a objeto para que los
          // componentes puedan hacer narrowing con confianza. El tipo
          // `data: unknown` del FetchBaseQueryError acepta cualquier shape.
          const err = result.error as FetchBaseQueryError;
          if (typeof err.data === "string") {
            try {
              const parsed = JSON.parse(err.data) as EntityCompilerErrorBody;
              const patched: FetchBaseQueryError = {
                ...err,
                data: parsed as unknown,
              } as FetchBaseQueryError;
              return { error: patched };
            } catch {
              // No era JSON — déjalo como string
            }
          }
          return { error: err };
        }

        const xml = (result.data as string) ?? "";
        // RTK Query expone `meta.response` cuando el `baseQuery` subyacente es
        // `fetchBaseQuery` (default). Cast seguro para leer el content-type.
        const meta = result.meta as
          | { response?: { headers: Headers } }
          | undefined;
        const contentType =
          meta?.response?.headers.get("content-type") ?? "application/xml";
        return {
          data: {
            xml,
            contentType,
            postedToEnactor: post,
          },
        };
      },
    }),
  }),
});

export const { useGetSupportedEntitiesQuery, useIngestEntityMutation } =
  entityCompilerApi;

/** Helpers de narrowing para el error del compiler. */
export function isCompilerError(err: unknown): err is FetchBaseQueryError {
  return (
    typeof err === "object" &&
    err !== null &&
    "status" in err
  );
}

export function isCompilerNotFound(err: unknown): boolean {
  return isCompilerError(err) && err.status === 404;
}

export function isCompilerBadRequest(err: unknown): boolean {
  return isCompilerError(err) && err.status === 400;
}

export function isCompilerUnauthorized(err: unknown): boolean {
  return isCompilerError(err) && err.status === 401;
}

export function isCompilerBusinessError(err: unknown): boolean {
  return isCompilerError(err) && err.status === 422;
}

export function isCompilerPostFailure(err: unknown): boolean {
  return isCompilerError(err) && err.status === 502;
}

export function isCompilerNetworkError(err: unknown): boolean {
  if (!isCompilerError(err)) return false;
  return (
    err.status === "FETCH_ERROR" ||
    err.status === "TIMEOUT_ERROR" ||
    err.status === "PARSING_ERROR"
  );
}

export function extractCompilerErrorMessage(err: unknown): string {
  if (!isCompilerError(err)) return "Error desconocido";

  // 401 custom: siempre guiamos al usuario sobre la env var, aunque el backend
  // mande otro mensaje. Puede ser (a) VITE_* no seteada en UI, (b) valor UI ≠
  // valor backend, (c) UI corre con token válido pero el backend relanzó con
  // uno nuevo. En todos los casos la acción del usuario es revisar la env var.
  if (err.status === 401) {
    return "Autenticación rechazada por el compiler. Revisa que VITE_ENTITY_COMPILER_AUTH_TOKEN del UI coincida EXACTAMENTE con ENTITY_COMPILER_AUTH_TOKEN del backend (incluido el prefijo 'Basic ').";
  }

  if (err.data && typeof err.data === "object" && "message" in err.data) {
    const msg = (err.data as EntityCompilerErrorBody).message;
    if (typeof msg === "string" && msg.trim().length > 0) return msg;
  }
  if (typeof err.data === "string" && err.data.trim().length > 0) {
    return err.data;
  }
  if (err.status === "FETCH_ERROR" || err.status === "TIMEOUT_ERROR") {
    return "No se pudo contactar al compilador";
  }
  return `Error ${err.status}`;
}
