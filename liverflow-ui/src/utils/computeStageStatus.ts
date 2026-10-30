import type { PipelineRunResponse } from "@/api/types";

export type StageState = "pending" | "active" | "completed" | "error";

export interface StageMetrics {
  state: StageState;
  /** Opcional: label corto (p.ej. "3 / 5"). */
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
 * Deriva el status visual de cada una de las 4 stages del pipeline a partir
 * del documento `PipelineRun` del backend. Función pura — testeable sin DOM.
 *
 * Reglas resumidas:
 *   - `gcs`           completed si existe `source.gcsMessageId`.
 *   - `orchestrator`  completed si `dispatchedAt` presente; error si run `STALLED` sin dispatchedAt.
 *   - `parser`        completed si `counters.parsed >= counters.expectedItems > 0`;
 *                     active si `0 < parsed < expectedItems`;
 *                     error si run `STALLED` o `PARTIAL`;
 *                     pending si todavía no se recibe nada.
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
  if (expected > 0 && parsed >= expected) {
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
  const parser: StageMetrics = {
    state: parserState,
    progressLabel:
      expected > 0
        ? `${parsed} / ${expected}`
        : parsed > 0
          ? `${parsed}`
          : undefined,
    timestamp: run.lastEventAt,
  };

  // --- Response (worker-messaging-response) ---
  let responseState: StageState;
  if (parsed > 0 && responded >= parsed) {
    responseState = "completed";
  } else if (run.status === "STALLED" || run.status === "PARTIAL") {
    responseState = responded < parsed ? "error" : "completed";
  } else if (responded > 0 && responded < parsed) {
    responseState = "active";
  } else if (parsed > 0) {
    responseState = "active";
  } else {
    responseState = "pending";
  }
  const response: StageMetrics = {
    state: responseState,
    progressLabel:
      parsed > 0
        ? accepted > 0
          ? `${responded} resp · ${accepted} ok`
          : `${responded} / ${parsed}`
        : undefined,
    timestamp: run.completedAt ?? run.lastEventAt,
  };

  return { gcs, orchestrator, parser, response };
}
