import type { PipelineRunResponse } from "@/api/types";

export type StageState =
  | "pending"
  | "active"
  | "completed"
  | "error"
  | "skipped";

export interface StageMetrics {
  state: StageState;
  /** Opcional: label corto (p.ej. "3 / 5" o "1 lote · 5 líneas"). */
  progressLabel?: string;
  /** Opcional: timestamp representativo. */
  timestamp?: string | null;
}

export interface PipelineStageStatuses {
  gcs: StageMetrics;
  orchestrator: StageMetrics;
  parser: StageMetrics; // worker-messaging-request = output del parser
  response: StageMetrics; // worker-messaging-response
}

/**
 * Determina si la entidad del run se procesa por lotes (batches XML que agrupan
 * múltiples registros por mensaje, como `prices` / `productPrice`) en lugar de
 * 1 XML por línea del archivo de entrada.
 */
export function isBatchEntity(entity?: string | null): boolean {
  if (!entity) return false;
  const normalized = entity.trim().toLowerCase();
  return normalized === "prices" || normalized === "productprice";
}

function allExpectedChunksReceived(run: PipelineRunResponse): boolean {
  const chunks = run.chunks ?? [];
  if (chunks.length === 0) return false;
  const maxDeclared = chunks.reduce(
    (max, ch) => Math.max(max, ch.totalChunkCount ?? 0),
    0,
  );
  return maxDeclared === 0 || chunks.length >= maxDeclared;
}

/**
 * Deriva el status visual de cada una de las 4 stages del pipeline a partir
 * del documento `PipelineRun` del backend. Función pura — testeable sin DOM.
 *
 * Reglas resumidas:
 *   - `gcs`           completed si existe `source.gcsMessageId`.
 *   - `orchestrator`  completed si `dispatchedAt` presente; error si run `STALLED` sin dispatchedAt.
 *   - `parser`        para entidades 1-a-1: completed si `counters.parsed >= counters.expectedItems > 0`;
 *                     para entidades por batch (`prices` / `productPrice`): completed si el run está `COMPLETED`
 *                     o si `parsed > 0` y todos los chunks esperados llegaron / recibieron respuesta;
 *                     active si sigue procesando; error si `STALLED` o `PARTIAL`.
 *   - `response`      completed si `counters.responded >= counters.parsed > 0`;
 *                     active si `0 < responded < parsed`;
 *                     error si run `STALLED`/`PARTIAL` con `responded < parsed`;
 *                     pending caso contrario.
 */
export function computeStageStatus(
  run: PipelineRunResponse,
): PipelineStageStatuses {
  const c = run.counters ?? {
    expectedItems: null,
    parsed: null,
    responded: null,
    accepted: null,
  };
  const expected = c.expectedItems ?? 0;
  const parsed = c.parsed ?? 0;
  const responded = c.responded ?? 0;
  const accepted = c.accepted ?? 0;
  const batchMode = isBatchEntity(run.entity);
  const isNoChangesCompleted =
    run.status === "COMPLETED" && parsed === 0 && responded === 0;

  // --- GCS ---
  const gcs: StageMetrics = {
    state: run.source?.gcsMessageId ? "completed" : "pending",
    timestamp: run.uploadedAt,
  };

  // --- Orchestrator ---
  let orchestratorState: StageState;
  if (run.dispatchedAt) {
    orchestratorState = "completed";
  } else if (run.status === "STALLED") {
    orchestratorState = "error";
  } else if (gcs.state === "completed") {
    orchestratorState = "active";
  } else {
    orchestratorState = "pending";
  }
  const orchestrator: StageMetrics = {
    state: orchestratorState,
    timestamp: run.dispatchedAt,
  };

  // --- Parser (worker-messaging-request) ---
  let parserState: StageState;
  if (batchMode) {
    if (
      run.status === "COMPLETED" ||
      (parsed > 0 && (allExpectedChunksReceived(run) || responded >= parsed))
    ) {
      parserState = "completed";
    } else if (run.status === "STALLED") {
      parserState = parsed > 0 ? "error" : "pending";
    } else if (run.status === "PARTIAL") {
      parserState = parsed > 0 ? "completed" : "error";
    } else if (parsed > 0 || orchestrator.state === "completed") {
      parserState = "active";
    } else {
      parserState = "pending";
    }
  } else if (run.status === "COMPLETED" || (expected > 0 && parsed >= expected)) {
    parserState = "completed";
  } else if (run.status === "STALLED") {
    parserState = parsed > 0 ? "error" : "pending";
  } else if (run.status === "PARTIAL") {
    parserState = "error";
  } else if (parsed > 0) {
    parserState = "active";
  } else if (orchestrator.state === "completed") {
    parserState = "active";
  } else {
    parserState = "pending";
  }

  let parserProgressLabel: string | undefined;
  if (isNoChangesCompleted) {
    parserProgressLabel =
      expected > 0
        ? `0 lotes · ${expected} líneas (sin cambios)`
        : "0 lotes (sin cambios)";
  } else if (batchMode) {
    if (parsed > 0 && expected > 0) {
      parserProgressLabel = `${parsed} ${parsed === 1 ? "lote" : "lotes"} · ${expected} líneas`;
    } else if (parsed > 0) {
      parserProgressLabel = `${parsed} ${parsed === 1 ? "lote" : "lotes"}`;
    } else if (expected > 0) {
      parserProgressLabel = `0 lotes · ${expected} líneas`;
    }
  } else {
    parserProgressLabel =
      expected > 0
        ? `${parsed} / ${expected}`
        : parsed > 0
          ? `${parsed}`
          : undefined;
  }

  const parser: StageMetrics = {
    state: parserState,
    progressLabel: parserProgressLabel,
    timestamp: run.lastEventAt,
  };

  // --- Response (worker-messaging-response) ---
  let responseState: StageState;
  if (isNoChangesCompleted) {
    responseState = "skipped";
  } else if (
    run.status === "COMPLETED" ||
    (parsed > 0 && responded >= parsed && accepted > 0)
  ) {
    responseState = "completed";
  } else if (run.status === "STALLED" || run.status === "PARTIAL") {
    responseState =
      responded < parsed || (batchMode && accepted <= 0)
        ? "error"
        : "completed";
  } else if (parsed > 0 && responded >= parsed) {
    responseState = "completed";
  } else if (responded > 0 && responded < parsed) {
    responseState = "active";
  } else if (parsed > 0) {
    responseState = "active";
  } else {
    responseState = "pending";
  }

  let responseProgressLabel: string | undefined;
  if (isNoChangesCompleted) {
    responseProgressLabel = "sin envío (duplicados)";
  } else if (parsed > 0) {
    responseProgressLabel =
      accepted > 0
        ? `${responded} resp · ${accepted} ok`
        : `${responded} / ${parsed}`;
  }

  const response: StageMetrics = {
    state: responseState,
    progressLabel: responseProgressLabel,
    timestamp: run.completedAt ?? run.lastEventAt,
  };

  return { gcs, orchestrator, parser, response };
}
