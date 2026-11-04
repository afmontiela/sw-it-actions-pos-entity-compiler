import { createApi, fetchBaseQuery } from "@reduxjs/toolkit/query/react";
import type { FetchBaseQueryError } from "@reduxjs/toolkit/query";
import type {
  ApiErrorBody,
  DomainSummaryDto,
  GetEventsParams,
  GetRunItemsParams,
  GetRunsParams,
  PageResponse,
  PipelineEventResponse,
  PipelineItemResponse,
  PipelineRunResponse,
  PriceBatchXmlResponse,
  PriceSkuDetail,
  RunItemRefParams,
} from "./types";

/**
 * Base URL del backend: tomado del env de build.
 * Default dev: `http://localhost:8081` (puerto del jar liverflow-backend).
 * El `.env.example` documenta cómo overridear para prod.
 */
const API_BASE_URL =
  (import.meta.env.VITE_API_BASE_URL as string | undefined) ??
  "http://localhost:8081";

export const API_ROOT = `${API_BASE_URL.replace(/\/$/, "")}/api/pipeline`;

/**
 * Shape normalizada del error del backend tal como lo expone RTK Query via
 * `error.data` cuando el server respondió con `{error, message, path}`.
 *
 * Los hooks reciben el tipo `FetchBaseQueryError` tipado por default; el
 * cast en los componentes se hace con el helper `isApiError` de abajo.
 */
export interface ApiError {
  status: number | "FETCH_ERROR" | "PARSING_ERROR" | "TIMEOUT_ERROR" | string;
  data?: ApiErrorBody;
}

export function isApiError(err: unknown): err is ApiError {
  return typeof err === "object" && err !== null && "status" in err;
}

export function isNotFound(err: unknown): boolean {
  return isApiError(err) && err.status === 404;
}

export function isBadRequest(err: unknown): boolean {
  return isApiError(err) && err.status === 400;
}

export function isServerError(err: unknown): boolean {
  return (
    isApiError(err) && typeof err.status === "number" && err.status >= 500
  );
}

export function isNetworkError(err: unknown): boolean {
  if (!isApiError(err)) return false;
  return (
    err.status === "FETCH_ERROR" ||
    err.status === "TIMEOUT_ERROR" ||
    err.status === "PARSING_ERROR"
  );
}

export function extractErrorMessage(err: unknown): string {
  if (!isApiError(err)) return "Error desconocido";
  if (err.data && typeof err.data === "object" && "message" in err.data) {
    return (err.data as ApiErrorBody).message;
  }
  if (err.status === "FETCH_ERROR" || err.status === "TIMEOUT_ERROR") {
    return "No se pudo contactar a LiverFlow Backend";
  }
  return `Error ${err.status}`;
}

/**
 * URL builders puros para los endpoints de items por corrida (lotes y SKUs) y DLQ.
 */
export function buildRunItemDetailPath(
  correlationId: string,
  fileName: string,
): string {
  return `/runs/${encodeURIComponent(correlationId)}/items/${encodeURIComponent(fileName)}`;
}

export function buildRunItemBatchXmlPath(
  correlationId: string,
  fileName: string,
): string {
  return `${buildRunItemDetailPath(correlationId, fileName)}/xml`;
}

export function buildRunItemSkusPath(
  correlationId: string,
  fileName: string,
): string {
  return `${buildRunItemDetailPath(correlationId, fileName)}/skus`;
}

export function buildRepublishDlqEventPath(eventId: string): string {
  return `/events/${encodeURIComponent(eventId)}/republish`;
}

/**
 * Helpers imperativos de fetch para los endpoints de items por corrida
 * (`GET /api/pipeline/runs/{correlationId}/items/{fileName}[/xml|/skus]`).
 */
async function getJson<T>(relativePath: string): Promise<T> {
  const response = await fetch(`${API_ROOT}${relativePath}`);
  if (!response.ok) {
    let data: ApiErrorBody | undefined;
    try {
      data = (await response.json()) as ApiErrorBody;
    } catch {
      data = undefined;
    }
    const err: ApiError = { status: response.status, data };
    throw err;
  }
  return (await response.json()) as T;
}

export async function fetchRunItemDetail(
  correlationId: string,
  fileName: string,
): Promise<PipelineItemResponse> {
  return getJson<PipelineItemResponse>(
    buildRunItemDetailPath(correlationId, fileName),
  );
}

export async function fetchRunItemBatchXml(
  correlationId: string,
  fileName: string,
): Promise<PriceBatchXmlResponse> {
  return getJson<PriceBatchXmlResponse>(
    buildRunItemBatchXmlPath(correlationId, fileName),
  );
}

export async function fetchRunItemSkus(
  correlationId: string,
  fileName: string,
): Promise<PriceSkuDetail[]> {
  return getJson<PriceSkuDetail[]>(
    buildRunItemSkusPath(correlationId, fileName),
  );
}

/**
 * baseQuery con normalización del shape de error del backend.
 * Garantiza que `error.data` siempre tiene forma `{error, message, path}`
 * o es `undefined` para errores de red/parse.
 */
const rawBaseQuery = fetchBaseQuery({
  baseUrl: API_ROOT,
  // No se envían credenciales — los endpoints son abiertos por diseño.
});

type BaseQueryArg = Parameters<typeof rawBaseQuery>[0];
type BaseQueryApi = Parameters<typeof rawBaseQuery>[1];
type BaseQueryExtra = Parameters<typeof rawBaseQuery>[2];

const baseQuery = async (
  args: BaseQueryArg,
  api: BaseQueryApi,
  extraOptions: BaseQueryExtra,
) => {
  const result = await rawBaseQuery(args, api, extraOptions);

  if (result.error) {
    const err = result.error as FetchBaseQueryError;
    // Si el backend respondió con shape {error, message, path}, lo dejamos tal cual.
    // Si no, loggeamos un warning para no perder el detalle.
    if (
      typeof err.status === "number" &&
      err.data &&
      typeof err.data === "object" &&
      "error" in err.data &&
      "message" in err.data
    ) {
      // ya tiene el shape esperado
    } else if (typeof err.status === "string") {
      // FETCH_ERROR / TIMEOUT_ERROR / PARSING_ERROR — sin body
    } else {
      // eslint-disable-next-line no-console
      console.warn(
        "[apiSlice] respuesta de error con shape inesperado:",
        err,
      );
    }
  }

  return result;
};

/**
 * Helper: elimina claves con valor `undefined` o `""` del objeto de params
 * para que no acaben como `?foo=` o `?foo=undefined` en la URL.
 */
function cleanParams(
  params: object,
): Record<string, string | number | boolean> {
  const out: Record<string, string | number | boolean> = {};
  for (const [k, v] of Object.entries(params)) {
    if (v === undefined || v === null || v === "") continue;
    out[k] = v as string | number | boolean;
  }
  return out;
}

export const apiSlice = createApi({
  reducerPath: "api",
  baseQuery,
  tagTypes: ["Run", "RunItems", "Item", "Events", "Event"],
  endpoints: (builder) => ({
    getRuns: builder.query<PageResponse<PipelineRunResponse>, GetRunsParams>({
      query: (params) => ({
        url: "/runs",
        params: cleanParams(params),
      }),
      providesTags: (result) =>
        result
          ? [
              ...result.items.map((r) => ({
                type: "Run" as const,
                id: r.correlationId,
              })),
              { type: "Run" as const, id: "LIST" },
            ]
          : [{ type: "Run" as const, id: "LIST" }],
    }),

    getRunById: builder.query<PipelineRunResponse, string>({
      query: (correlationId) => `/runs/${encodeURIComponent(correlationId)}`,
      providesTags: (_result, _err, correlationId) => [
        { type: "Run", id: correlationId },
      ],
    }),

    getRunItems: builder.query<
      PageResponse<PipelineItemResponse>,
      GetRunItemsParams
    >({
      query: ({ correlationId, ...rest }) => ({
        url: `/runs/${encodeURIComponent(correlationId)}/items`,
        params: cleanParams(rest),
      }),
      providesTags: (_result, _err, { correlationId }) => [
        { type: "RunItems", id: correlationId },
      ],
    }),

    getItemByFileName: builder.query<PipelineItemResponse, string>({
      query: (fileName) => `/items/${encodeURIComponent(fileName)}`,
      providesTags: (_result, _err, fileName) => [
        { type: "Item", id: fileName },
      ],
    }),

    getRunItemDetail: builder.query<PipelineItemResponse, RunItemRefParams>({
      query: ({ correlationId, fileName }) =>
        buildRunItemDetailPath(correlationId, fileName),
      providesTags: (_result, _err, { correlationId, fileName }) => [
        { type: "Item", id: `${correlationId}:${fileName}` },
        { type: "Item", id: fileName },
      ],
    }),

    getRunItemBatchXml: builder.query<PriceBatchXmlResponse, RunItemRefParams>({
      query: ({ correlationId, fileName }) =>
        buildRunItemBatchXmlPath(correlationId, fileName),
    }),

    getRunItemSkus: builder.query<PriceSkuDetail[], RunItemRefParams>({
      query: ({ correlationId, fileName }) =>
        buildRunItemSkusPath(correlationId, fileName),
      providesTags: (_result, _err, { correlationId, fileName }) => [
        { type: "Item", id: `${correlationId}:${fileName}` },
      ],
    }),

    getEvents: builder.query<
      PageResponse<PipelineEventResponse>,
      GetEventsParams
    >({
      query: (params) => ({
        url: "/events",
        params: cleanParams(params),
      }),
      providesTags: [{ type: "Events", id: "LIST" }],
    }),

    /**
     * Detalle de un evento por su `_id` de Mongo (24-char hex). Deliberadamente SIN
     * `pollingInterval`: un `PipelineEvent` es append-only, salvo los campos de
     * auditoría de reenvío DLQ (`republishedAt`, `republishedMessageId`, `republishCount`)
     * que invalidan explícitamente el tag `Event:<id>` al ejecutarse `republishDlqEvent`.
     */
    getEventById: builder.query<PipelineEventResponse, string>({
      query: (eventId) => `/events/${encodeURIComponent(eventId)}`,
      providesTags: (_result, _err, eventId) => [{ type: "Event", id: eventId }],
    }),

    /**
     * Reenvía un evento en `stage == "DLQ"` a su tópico principal de Pub/Sub
     * (`POST /api/pipeline/events/{eventId}/republish`). Invalida el evento, la lista
     * de eventos y el run asociado (por `correlationId`) además de la lista de runs.
     */
    republishDlqEvent: builder.mutation<PipelineEventResponse, string>({
      query: (eventId) => ({
        url: buildRepublishDlqEventPath(eventId),
        method: "POST",
      }),
      invalidatesTags: (result, _err, eventId) => [
        { type: "Event", id: eventId },
        { type: "Events", id: "LIST" },
        { type: "Run", id: "LIST" },
        ...(result?.correlationId
          ? [{ type: "Run" as const, id: result.correlationId }]
          : []),
      ],
    }),

    /**
     * Catálogo de dominios de comercio unificado y sus contadores agregados de runs
     * (`GET /api/pipeline/domains`). Usa `providesTags: [{ type: "Run", id: "LIST" }]`
     * para que cualquier frame WebSocket `run.created` o `run.updated` dispare un
     * refetch automático del dashboard sin añadir un tag ni wire-format nuevo.
     */
    getDomains: builder.query<DomainSummaryDto[], void>({
      query: () => "/domains",
      providesTags: [{ type: "Run", id: "LIST" }],
    }),
  }),
});

export const {
  useGetRunsQuery,
  useGetRunByIdQuery,
  useGetRunItemsQuery,
  useGetItemByFileNameQuery,
  useGetRunItemDetailQuery,
  useGetRunItemBatchXmlQuery,
  useLazyGetRunItemBatchXmlQuery,
  useGetRunItemSkusQuery,
  useGetEventsQuery,
  useGetEventByIdQuery,
  useRepublishDlqEventMutation,
  useGetDomainsQuery,
} = apiSlice;
