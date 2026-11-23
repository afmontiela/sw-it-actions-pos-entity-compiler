/**
 * TypeScript projections de los DTOs del backend liverflow-backend.
 *
 * Mantenido 1:1 contra:
 *   liverflow-backend/src/main/java/org/poscompiler/liverflow/query/rest/dto/*.java
 *   liverflow-backend/src/main/java/org/poscompiler/liverflow/shared/persistence/model/*.java
 *
 * Cambios al DTO del backend deben reflejarse aquí ANTES de que el UI pueda
 * consumir el nuevo campo. Verificación: openspec/specs/pos-entity-monitor/spec.md
 * (requirements "Listado paginado de runs..." → "Los endpoints `/api/pipeline/**`
 * son abiertos").
 */

// ---------------------------------------------------------------------------
// Enums (strings serializados por Jackson)
// ---------------------------------------------------------------------------

export type RunStatus =
  | "UPLOADED"
  | "DISPATCHED"
  | "IN_PROGRESS"
  | "COMPLETED"
  | "PARTIAL"
  | "STALLED"
  | "CONTROL_MISMATCH";

export const RUN_STATUSES: RunStatus[] = [
  "UPLOADED",
  "DISPATCHED",
  "IN_PROGRESS",
  "COMPLETED",
  "PARTIAL",
  "STALLED",
  "CONTROL_MISMATCH",
];

export type ItemStatus = "PARSED" | "PARSED_PENDING" | "ACCEPTED" | "REJECTED";

export const ITEM_STATUSES: ItemStatus[] = [
  "PARSED",
  "PARSED_PENDING",
  "ACCEPTED",
  "REJECTED",
];

export type PipelineStage =
  | "GCS_UPLOAD"
  | "ORCHESTRATOR_CONTROL"
  | "ORCHESTRATOR"
  | "DLQ"
  | "PARSER_TELEMETRY"
  | "WORKER_PERSISTENCE"
  | "WORKER_MESSAGING_REQUEST"
  | "WORKER_MESSAGING_RESPONSE";

export const PIPELINE_STAGES: PipelineStage[] = [
  "GCS_UPLOAD",
  "ORCHESTRATOR_CONTROL",
  "ORCHESTRATOR",
  "DLQ",
  "PARSER_TELEMETRY",
  "WORKER_PERSISTENCE",
  "WORKER_MESSAGING_REQUEST",
  "WORKER_MESSAGING_RESPONSE",
];

export type ListenerName =
  | "gcs-upload"
  | "orchestrator-control"
  | "orchestrator-exrates"
  | "orchestrator-prices"
  | "orchestrator-prices-dlq"
  | "worker-parser-telemetry"
  | "worker-persistence"
  | "worker-messaging-request"
  | "worker-messaging-response";

export const LISTENER_NAMES: ListenerName[] = [
  "gcs-upload",
  "orchestrator-control",
  "orchestrator-exrates",
  "orchestrator-prices",
  "orchestrator-prices-dlq",
  "worker-parser-telemetry",
  "worker-persistence",
  "worker-messaging-request",
  "worker-messaging-response",
];

// ---------------------------------------------------------------------------
// DTOs
// ---------------------------------------------------------------------------

export interface PageResponse<T> {
  items: T[];
  totalCount: number;
  page: number;
  pageSize: number;
}

export interface PipelineRunBigQuerySource {
  projectId: string | null;
  dataset: string | null;
  viewName: string | null;
  jobId: string | null;
  queryTimestamp: string | null;
  filterCriteria: string | null;
}

export interface PipelineRunSource {
  type?: string | null;
  uri?: string | null;
  bucket: string | null;
  objectId: string | null;
  generation: string | null;
  gcsMessageId: string | null;
  size: number | null;
  md5Hash: string | null;
  bigQuery?: PipelineRunBigQuerySource | null;
  /**
   * 24-char hex (ObjectId) apuntando al `pipelineEvents._id` del evento `gcs-upload`
   * que originó este `source`. `null` para runs legacy (previos a esta feature) o
   * cuando el upload aún no ha llegado (reordering tolerado — se backfillea al
   * recibir el upload).
   */
  uploadEventId: string | null;
  /**
   * 24-char hex (ObjectId) apuntando al `pipelineEvents._id` del evento del
   * orchestrator que creó este run. `null` para runs legacy. Se setea on-insert
   * (en el `applyOrchestrator`) y nunca se backfillea después.
   */
  orchestratorEventId: string | null;
}

export interface PipelineRunControl {
  headerRaw: string | null;
  expectedRecords: number | null;
  physicalRecords: number | null;
  matches: boolean | null;
  discrepancy: number | null;
  status: string | null;
  totalChunkCount: number | null;
  eventId: string | null;
}

export interface PipelineRunErrorSample {
  chunkIndex: number | null;
  line: number | null;
  recordKey: string | null;
  errorCode: string | null;
  message: string | null;
  lineNumber?: number | null;
  reasonCode?: string | null;
  reasonMessage?: string | null;
  rawPreview?: string | null;
}

export interface PipelineRunParserTelemetry {
  expectedChunkRecords?: number | null;
  recordsRead: number | null;
  recordsValidFormat: number | null;
  recordsInvalidFormat: number | null;
  recordsFilteredOut: number | null;
  completedChunks: number | null;
  processedChunkIndices?: number[] | null;
  errorsSample: PipelineRunErrorSample[] | null;
  eventIds: string[] | null;
}

export interface PipelineRunPersistedBatch {
  chunkIndex: number | null;
  batchSeq: number | null;
  batchKey: string | null;
  fileName: string | null;
  recordCount: number | null;
}

export interface PipelineRunWorkerPersistence {
  stateCollection: string | null;
  batchesCollection: string | null;
  recordsEvaluated: number | null;
  recordsInserted: number | null;
  recordsUpdated: number | null;
  recordsUnchanged: number | null;
  recordsDbError: number | null;
  recordsToEmit: number | null;
  batchesSaved: number | null;
  completedChunks: number | null;
  processedChunkIndices?: number[] | null;
  batches: PipelineRunPersistedBatch[] | null;
  eventIds: string[] | null;
}

export interface PipelineRunChunk {
  chunkIndex: number | null;
  totalChunkCount: number | null;
  startLine: number | null;
  endLine: number | null;
  filePath: string | null;
  messageId: string | null;
}

export interface PipelineRunCounters {
  expectedItems: number | null;
  parsed: number | null;
  responded: number | null;
  accepted: number | null;
  dlq?: number | null;
}

export interface PipelineRunResponse {
  correlationId: string;
  entity: string | null;
  source: PipelineRunSource | null;
  control?: PipelineRunControl | null;
  parserTelemetry?: PipelineRunParserTelemetry | null;
  workerPersistence?: PipelineRunWorkerPersistence | null;
  chunks: PipelineRunChunk[] | null;
  counters: PipelineRunCounters | null;
  /**
   * Status del run. Documentado como non-null en el backend, pero en la práctica
   * runs legacy (docs creados antes de que `PipelineRun.status` fuera obligatorio
   * en el modelo Mongo) llegan con `null`. Los consumidores DEBEN manejar el caso
   * `null` defensivamente — p.ej. `RunStatusBadge` renderiza "desconocido".
   */
  status: RunStatus | null;
  uploadedAt: string | null;
  dispatchedAt: string | null;
  lastEventAt: string | null;
  completedAt: string | null;
}

export interface PipelineItemParsed {
  messageId: string | null;
  moduleName: string | null;
  publishedAt: string | null;
  data: Record<string, unknown> | null;
  /**
   * 24-char hex (ObjectId) apuntando al `pipelineEvents._id` del evento
   * `worker-messaging-request` cuyo XML pobló este `parsed` block. `null` para
   * items legacy (previos a esta feature) o cuando `parsed` aún no se ha poblado
   * (status `PARSED_PENDING`).
   */
  eventId: string | null;
}

export interface PipelineItemResponseEntry {
  messageId: string;
  publishedAt: string | null;
  acceptedCount: number | null;
  /**
   * 24-char hex (ObjectId) apuntando al `pipelineEvents._id` del evento
   * `worker-messaging-response` que produjo esta entrada. `null` para entradas
   * legacy (previas a esta feature).
   */
  eventId: string | null;
}

export interface PipelineItemResponse {
  fileName: string;
  correlationId: string | null;
  entity: string | null;
  parsed: PipelineItemParsed | null;
  responses: PipelineItemResponseEntry[];
  responseCount: number;
  status: ItemStatus;
  updatedAt: string | null;
}

/**
 * Projection on-demand de un lote en `priceBatches`
 * (`GET /api/pipeline/runs/{correlationId}/items/{fileName}/xml`).
 */
export interface PriceBatchXmlResponse {
  correlationId: string;
  fileName: string;
  enactorFileName: string | null;
  batchKey: string | null;
  batchSeq: number | null;
  chunkIndex: number | null;
  filePath: string | null;
  skuCount: number | null;
  skus: string[];
  publishStatus: string | null;
  publishedAt: string | null;
  xmlContent: string | null;
}

/**
 * Detalle de precio por canal (`epl` o `eplf`) dentro de un documento de `prices`.
 */
export interface PriceChannelDetail {
  priceCents: number | null;
  currencyId: string | null;
  startDate: string | null;
  endDate: string | null;
  priceContext: string | null;
  revision: number | null;
  publicationState: string | null;
  publishedAt: string | null;
}

/**
 * Projection on-demand de un SKU en `prices`
 * (`GET /api/pipeline/runs/{correlationId}/items/{fileName}/skus`).
 */
export interface PriceSkuDetail {
  sku: string;
  correlationId: string | null;
  active: boolean;
  createdAt: string | null;
  updatedAt: string | null;
  epl: PriceChannelDetail | null;
  eplf: PriceChannelDetail | null;
}

export interface PipelineEventResponse {
  id: string;
  listener: string;
  stage: PipelineStage | string;
  messageId: string;
  correlationId: string | null;
  fileName: string | null;
  moduleName: string | null;
  attributes: Record<string, string>;
  payloadRaw: string | null;
  publishTime: string;
  receivedAt: string | null;
  republishedAt?: string | null;
  republishedMessageId?: string | null;
  republishCount?: number | null;
}

export type PipelineEventDto = PipelineEventResponse;

export interface DomainCountersDto {
  inProgress: number;
  completed: number;
  failed: number;
  total: number;
}

export interface DomainSummaryDto {
  id: string;
  name: string;
  description: string;
  entities: string[];
  endpoints: string[];
  counters: DomainCountersDto;
}

// ---------------------------------------------------------------------------
// Error shape (devuelto por GlobalExceptionHandler del backend)
// ---------------------------------------------------------------------------

export interface ApiErrorBody {
  error: "BAD_REQUEST" | "NOT_FOUND" | "INTERNAL_ERROR" | string;
  message: string;
  path: string;
}

// ---------------------------------------------------------------------------
// Query params (type-safe para los hooks)
// ---------------------------------------------------------------------------

export interface GetRunsParams {
  page?: number;
  pageSize?: number;
  status?: RunStatus;
  entity?: string;
  from?: string;
  to?: string;
}

export interface GetRunItemsParams {
  correlationId: string;
  page?: number;
  pageSize?: number;
  status?: ItemStatus;
}

export interface RunItemRefParams {
  correlationId: string;
  fileName: string;
}

export interface GetEventsParams {
  page?: number;
  pageSize?: number;
  correlationId?: string;
  listener?: string;
  stage?: PipelineStage;
  from?: string;
  to?: string;
}
