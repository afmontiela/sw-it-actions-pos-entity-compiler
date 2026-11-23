import type {
  PipelineItemResponse,
  PipelineRunPersistedBatch,
  PipelineRunResponse,
} from "@/api/types";
import {
  describeBatchExchange,
  type RequestMark,
  type ResponseMark,
} from "@/features/runs/batchExchange";
import {
  ackForBatch,
  batchCoords,
  canonicalBatchName,
  chunkSeqKey,
  overlayExchange,
  type BatchAck,
} from "@/utils/batchAck";
import type { StageState } from "@/utils/computeStageStatus";

/** Lotes dibujados uno a uno. Una corrida de precios cabe completa. */
export const BATCH_LANE_CAP = 12;

export interface BatchLane {
  fileName: string;
  chunkIndex: number | null;
  batchSeq: number | null;
  request: StageState;
  response: StageState;
  requestLabel: RequestMark;
  responseLabel: ResponseMark;
  acceptedCount: number | null;
}

export interface BatchLaneSummary {
  hiddenCount: number;
  label: string;
  request: StageState;
  response: StageState;
  chunkIndexes: Array<number | null>;
}

export interface BatchLaneModel {
  lanes: BatchLane[];
  summary: BatchLaneSummary | null;
}

const STATE_RANK: Record<StageState, number> = {
  completed: 0,
  skipped: 1,
  pending: 2,
  active: 3,
  error: 4,
};

function worst(states: StageState[]): StageState {
  return states.reduce(
    (acc, state) => (STATE_RANK[state] > STATE_RANK[acc] ? state : acc),
    "completed" as StageState,
  );
}

export function requestMarkState(label: RequestMark): StageState {
  return label === "Enviado" ? "completed" : "pending";
}

export function responseMarkState(label: ResponseMark): StageState {
  if (label === "Aceptado") return "completed";
  if (label === "Rechazado") return "error";
  if (label === "Esperando") return "active";
  return "pending";
}

interface DraftBatch {
  fileName: string;
  chunkIndex: number | null;
  batchSeq: number | null;
  item: PipelineItemResponse | null;
}

function emptyItem(fileName: string): PipelineItemResponse {
  return {
    fileName,
    correlationId: null,
    entity: null,
    parsed: null,
    responses: [],
    responseCount: 0,
    status: "PARSED",
    updatedAt: null,
  };
}

function indexDraft(map: Map<string, DraftBatch>, draft: DraftBatch) {
  const name = canonicalBatchName(draft.fileName);
  if (name != null) map.set(name, draft);
  const key = chunkSeqKey(draft.chunkIndex, draft.batchSeq);
  if (key != null) map.set(key, draft);
}

function remember(
  map: Map<string, DraftBatch>,
  batch: PipelineRunPersistedBatch,
) {
  const fileName = batch.fileName ?? batch.batchKey;
  const canonical = canonicalBatchName(fileName);
  const key = canonical ?? chunkSeqKey(batch.chunkIndex, batch.batchSeq);
  if (key == null) return;
  const existing = map.get(key);
  if (existing) {
    if (existing.chunkIndex == null) existing.chunkIndex = batch.chunkIndex;
    if (existing.batchSeq == null) existing.batchSeq = batch.batchSeq;
    indexDraft(map, existing);
    return;
  }
  const draft: DraftBatch = {
    fileName: canonical ?? fileName ?? key,
    chunkIndex: batch.chunkIndex,
    batchSeq: batch.batchSeq,
    item: null,
  };
  indexDraft(map, draft);
}

function attachItem(map: Map<string, DraftBatch>, item: PipelineItemResponse) {
  const canonical = canonicalBatchName(item.fileName);
  const coords = batchCoords(item.fileName);
  const coordsKey = coords == null ? null : chunkSeqKey(coords.chunk, coords.seq);
  const existing =
    (canonical != null ? map.get(canonical) : undefined) ??
    (coordsKey != null ? map.get(coordsKey) : undefined);
  if (existing) {
    existing.item = item;
    if (canonical != null) existing.fileName = canonical;
    if (existing.chunkIndex == null && coords != null) existing.chunkIndex = coords.chunk;
    if (existing.batchSeq == null && coords != null) existing.batchSeq = coords.seq;
    return;
  }
  map.set(canonical ?? item.fileName, {
    fileName: canonical ?? item.fileName,
    chunkIndex: coords?.chunk ?? null,
    batchSeq: coords?.seq ?? null,
    item,
  });
  const created = map.get(canonical ?? item.fileName);
  if (created) indexDraft(map, created);
}

/**
 * Carriles de Worker Messaging. `null` cuando hay uno o ningún lote:
 * el diagrama se queda en un solo request y un solo response.
 */
export function deriveBatchLanes(
  run: PipelineRunResponse,
  items: PipelineItemResponse[] = [],
  acks: Map<string, BatchAck> = new Map(),
): BatchLaneModel | null {
  const map = new Map<string, DraftBatch>();
  for (const batch of run.workerPersistence?.batches ?? []) {
    remember(map, batch);
  }
  for (const item of items) {
    attachItem(map, item);
  }

  const ordered = [...new Set(map.values())].sort((a, b) => {
    const byChunk = (a.chunkIndex ?? Number.MAX_SAFE_INTEGER) - (b.chunkIndex ?? Number.MAX_SAFE_INTEGER);
    if (byChunk !== 0) return byChunk;
    const bySeq = (a.batchSeq ?? Number.MAX_SAFE_INTEGER) - (b.batchSeq ?? Number.MAX_SAFE_INTEGER);
    if (bySeq !== 0) return bySeq;
    return a.fileName.localeCompare(b.fileName);
  });

  if (ordered.length <= 1) return null;

  const lanes = ordered.map((draft): BatchLane => {
    const exchange = overlayExchange(
      describeBatchExchange(draft.item ?? emptyItem(draft.fileName)),
      ackForBatch(acks, draft.fileName, draft.chunkIndex, draft.batchSeq),
    );
    return {
      fileName: draft.fileName,
      chunkIndex: draft.chunkIndex,
      batchSeq: draft.batchSeq,
      request: requestMarkState(exchange.requestLabel),
      response: responseMarkState(exchange.responseLabel),
      requestLabel: exchange.requestLabel,
      responseLabel: exchange.responseLabel,
      acceptedCount: exchange.acceptedCount,
    };
  });

  const visible = lanes.slice(0, BATCH_LANE_CAP);
  const hidden = lanes.slice(BATCH_LANE_CAP);
  return {
    lanes: visible,
    summary:
      hidden.length === 0
        ? null
        : {
            hiddenCount: hidden.length,
            label: `+${hidden.length} lotes`,
            request: worst(hidden.map((lane) => lane.request)),
            response: worst(hidden.map((lane) => lane.response)),
            chunkIndexes: hidden.map((lane) => lane.chunkIndex),
          },
  };
}
