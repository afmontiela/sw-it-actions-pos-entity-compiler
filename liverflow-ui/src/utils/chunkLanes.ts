import type { PipelineRunResponse } from "@/api/types";
import {
  computeStageStatus,
  type StageState,
} from "@/utils/computeStageStatus";

/** Carriles dibujados uno a uno. El resto se resume en un solo nodo. */
export const CHUNK_LANE_CAP = 6;

export interface ChunkLane {
  chunkIndex: number;
  startLine: number | null;
  endLine: number | null;
  telemetry: StageState;
  persistence: StageState;
}

export interface ChunkLaneSummary {
  hiddenCount: number;
  /** Texto visible, p.ej. "+4 chunks". */
  label: string;
  telemetry: StageState;
  persistence: StageState;
}

export interface ChunkLaneModel {
  lanes: ChunkLane[];
  summary: ChunkLaneSummary | null;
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

function isControlAborted(run: PipelineRunResponse): boolean {
  return (
    run.status === "CONTROL_MISMATCH" ||
    run.control?.matches === false ||
    (run.control?.status != null && run.control.status.startsWith("ABORTED"))
  );
}

/**
 * Índices que deben bifurcar el worker-parser.
 * `null` = un solo carril (un chunk, total ausente, o aborto de control).
 */
function bifurcationIndices(run: PipelineRunResponse): number[] | null {
  if (isControlAborted(run)) return null;

  const explicit = run.control?.totalChunkCount;
  if (explicit === 0) return null;

  const chunks = run.chunks ?? [];
  const maxDeclared = chunks.reduce(
    (max, chunk) => Math.max(max, chunk.totalChunkCount ?? 0),
    0,
  );
  const declared =
    explicit != null && explicit > 0
      ? explicit
      : maxDeclared > 0
        ? maxDeclared
        : null;

  if (declared != null && declared > 1) {
    return Array.from({ length: declared }, (_, index) => index);
  }

  const present = [
    ...new Set(
      chunks
        .map((chunk) => chunk.chunkIndex)
        .filter((index): index is number => index != null),
    ),
  ].sort((a, b) => a - b);

  if (present.length <= 1) return null;
  return present;
}

function indexSet(values: number[] | null | undefined): Set<number> | null {
  if (values == null || values.length === 0) return null;
  return new Set(values);
}

type Closed = "error" | "completed" | "skipped";

function telemetryClosed(
  index: number,
  run: PipelineRunResponse,
  total: number,
): Closed | "open" {
  const samples = run.parserTelemetry?.errorsSample ?? [];
  if (samples.some((sample) => sample.chunkIndex === index)) return "error";

  const processed = indexSet(run.parserTelemetry?.processedChunkIndices);
  if (processed?.has(index)) return "completed";

  const completedChunks = run.parserTelemetry?.completedChunks ?? 0;
  if (processed == null && completedChunks >= total) return "completed";

  return "open";
}

function persistenceClosed(
  index: number,
  run: PipelineRunResponse,
  total: number,
  telemetry: StageState,
): Closed | "open" {
  const processed = indexSet(run.workerPersistence?.processedChunkIndices);
  if (processed?.has(index)) return "completed";

  const completedChunks = run.workerPersistence?.completedChunks ?? 0;
  if (processed == null && completedChunks >= total) return "completed";

  if (telemetry === "error") return "skipped";

  return "open";
}

function resolveOpen(
  indices: number[],
  closed: Array<Closed | "open">,
  orchestratorDone: boolean,
  eligible: (index: number) => boolean,
): StageState[] {
  const openIndices = indices.filter(
    (index, position) => closed[position] === "open" && eligible(index),
  );
  const frontier = orchestratorDone ? openIndices[0] : undefined;

  return indices.map((index, position) => {
    const state = closed[position]!;
    if (state !== "open") return state;
    if (!eligible(index)) return "pending";
    return index === frontier ? "active" : "pending";
  });
}

/**
 * Estado de cada chunk, sin el tope de dibujo. Vacío cuando no hay bifurcación.
 */
export function chunkLaneLookup(run: PipelineRunResponse): Map<number, ChunkLane> {
  const lanes = allChunkLanes(run);
  return new Map((lanes ?? []).map((lane) => [lane.chunkIndex, lane]));
}

function allChunkLanes(run: PipelineRunResponse): ChunkLane[] | null {
  const indices = bifurcationIndices(run);
  if (indices == null) return null;

  const orchestratorDone =
    computeStageStatus(run).orchestrator.state === "completed";
  const total = indices.length;

  const telemetryClosedStates = indices.map((index) =>
    telemetryClosed(index, run, total),
  );
  const telemetry = resolveOpen(
    indices,
    telemetryClosedStates,
    orchestratorDone,
    () => true,
  );

  const persistenceClosedStates = indices.map((index, position) =>
    persistenceClosed(index, run, total, telemetry[position]!),
  );
  const persistence = resolveOpen(
    indices,
    persistenceClosedStates,
    orchestratorDone,
    (index) => telemetry[indices.indexOf(index)] === "completed",
  );

  const byIndex = new Map<number, { startLine: number | null; endLine: number | null }>();
  for (const chunk of run.chunks ?? []) {
    if (chunk.chunkIndex == null || byIndex.has(chunk.chunkIndex)) continue;
    byIndex.set(chunk.chunkIndex, {
      startLine: chunk.startLine,
      endLine: chunk.endLine,
    });
  }

  const all: ChunkLane[] = indices.map((chunkIndex, position) => {
    const meta = byIndex.get(chunkIndex);
    return {
      chunkIndex,
      startLine: meta?.startLine ?? null,
      endLine: meta?.endLine ?? null,
      telemetry: telemetry[position]!,
      persistence: persistence[position]!,
    };
  });

  return all;
}

/**
 * Carriles del worker-parser. `null` cuando el diagrama debe quedarse en un
 * solo par telemetría → persistencia.
 */
export function deriveChunkLanes(
  run: PipelineRunResponse,
): ChunkLaneModel | null {
  const all = allChunkLanes(run);
  if (all == null) return null;

  const visible = all.slice(0, CHUNK_LANE_CAP);
  const hidden = all.slice(CHUNK_LANE_CAP);
  const summary =
    hidden.length === 0
      ? null
      : {
          hiddenCount: hidden.length,
          label: `+${hidden.length} chunks`,
          telemetry: worst(hidden.map((lane) => lane.telemetry)),
          persistence: worst(hidden.map((lane) => lane.persistence)),
        };

  return { lanes: visible, summary };
}
