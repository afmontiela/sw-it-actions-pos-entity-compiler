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
  /** Opcional: override dinámico de título/subtítulo/icono para el nodo. */
  label?: string;
  sub?: string;
  icon?: string;
}

export interface PipelineStageStatuses {
  gcs: StageMetrics;
  orchestrator: StageMetrics;
  parserTelemetry: StageMetrics;
  workerPersistence: StageMetrics;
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

export function getTotalExpectedChunks(run: PipelineRunResponse): number {
  if (run.control?.totalChunkCount && run.control.totalChunkCount > 0) {
    return run.control.totalChunkCount;
  }
  const chunks = run.chunks ?? [];
  const maxDeclared = chunks.reduce(
    (max, ch) => Math.max(max, ch.totalChunkCount ?? 0),
    0,
  );
  if (maxDeclared > 0) {
    return maxDeclared;
  }
  return chunks.length > 0 ? chunks.length : 1;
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
 * Deriva el status visual de cada una de las 6 stages del pipeline a partir
 * del documento `PipelineRun` del backend. Función pura — testeable sin DOM.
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
  const totalExpectedChunks = getTotalExpectedChunks(run);

  const isBigQuerySource = run.source?.type === "BIGQUERY_VIEW";
  const isControlAborted =
    run.status === "CONTROL_MISMATCH" ||
    run.control?.matches === false ||
    (run.control?.status != null && run.control.status.startsWith("ABORTED"));

  // --- 1. Origen (GCS Upload / BigQuery View) ---
  const gcs: StageMetrics = isBigQuerySource
    ? {
        state: "completed",
        label: "BigQuery View",
        sub: "bigquery",
        icon: "🔍",
        progressLabel: run.source?.bigQuery?.viewName ?? undefined,
        timestamp:
          run.source?.bigQuery?.queryTimestamp ??
          run.uploadedAt ??
          run.dispatchedAt,
      }
    : {
        state: run.source?.gcsMessageId ? "completed" : "pending",
        label: "GCS Upload",
        sub: "storage",
        icon: "📦",
        timestamp: run.uploadedAt,
      };

  // --- 2. Orchestrator & Control ---
  let orchestratorState: StageState;
  let orchestratorProgressLabel: string | undefined;

  if (isControlAborted) {
    orchestratorState = "error";
    if (run.control?.status === "ABORTED_INVALID_HEADER") {
      orchestratorProgressLabel = `cabecera inválida (${run.control.headerRaw ?? "sin [n]"})`;
    } else if (run.control?.expectedRecords != null) {
      orchestratorProgressLabel = `${run.control.physicalRecords ?? 0} / ${run.control.expectedRecords} (descuadre ${run.control.discrepancy ?? 0})`;
    } else {
      orchestratorProgressLabel = "cifra control inválida";
    }
  } else if (run.dispatchedAt || run.control?.status === "DISPATCHED") {
    orchestratorState = "completed";
    if (run.control?.expectedRecords != null) {
      orchestratorProgressLabel = `Control OK · ${run.control.physicalRecords ?? run.control.expectedRecords} regs`;
    }
  } else if (run.status === "STALLED") {
    orchestratorState = "error";
  } else if (gcs.state === "completed") {
    orchestratorState = "active";
  } else {
    orchestratorState = "pending";
  }

  const orchestrator: StageMetrics = {
    state: orchestratorState,
    progressLabel: orchestratorProgressLabel,
    timestamp: run.dispatchedAt ?? run.lastEventAt,
  };

  if (isControlAborted) {
    const skippedStage: StageMetrics = {
      state: "skipped",
      progressLabel: "abortado por control",
      timestamp: run.completedAt ?? run.lastEventAt,
    };
    return {
      gcs,
      orchestrator,
      parserTelemetry: skippedStage,
      workerPersistence: skippedStage,
      parser: skippedStage,
      response: skippedStage,
    };
  }

  // --- 3. Parser Telemetry ---
  let parserTelemetryState: StageState;
  let parserTelemetryLabel: string | undefined;
  const pt = run.parserTelemetry;
  const ptValid = pt?.recordsValidFormat ?? 0;
  const ptInvalid =
    pt != null
      ? Math.max(pt.recordsInvalidFormat ?? 0, pt.errorsSample?.length ?? 0)
      : 0;
  const ptFiltered = pt?.recordsFilteredOut ?? 0;
  const ptCompletedChunks = pt?.completedChunks ?? 0;
  const allPtChunksDone =
    pt != null &&
    totalExpectedChunks > 0 &&
    ptCompletedChunks >= totalExpectedChunks;
  const ptAllInvalid =
    pt != null &&
    ptValid === 0 &&
    ptInvalid > 0 &&
    parsed === 0 &&
    (run.workerPersistence == null ||
      (run.workerPersistence.batchesSaved ?? 0) === 0);

  if (pt != null) {
    if (
      ptAllInvalid ||
      ((run.status === "STALLED" || run.status === "PARTIAL") &&
        !allPtChunksDone)
    ) {
      parserTelemetryState = "error";
    } else if (
      allPtChunksDone ||
      run.status === "COMPLETED" ||
      run.status === "PARTIAL"
    ) {
      parserTelemetryState = "completed";
    } else if (
      ptCompletedChunks > 0 ||
      (pt.recordsRead ?? 0) > 0 ||
      orchestrator.state === "completed"
    ) {
      parserTelemetryState = "active";
    } else {
      parserTelemetryState = "pending";
    }

    const parts = [`${ptValid} válidos`];
    if (ptInvalid > 0) {
      const isSampleCapped =
        (pt.recordsInvalidFormat ?? 0) === 0 &&
        (pt.errorsSample?.length ?? 0) >= 50;
      parts.push(`${isSampleCapped ? "≥" : ""}${ptInvalid} inválidos`);
    }
    if (ptFiltered > 0) parts.push(`${ptFiltered} filtrados`);
    if (
      totalExpectedChunks > 1 &&
      ptCompletedChunks > 0 &&
      ptCompletedChunks < totalExpectedChunks
    ) {
      parts.push(`${ptCompletedChunks}/${totalExpectedChunks} chunks`);
    }
    parserTelemetryLabel = parts.join(" · ");
  } else {
    if (run.status === "COMPLETED" || parsed > 0 || isNoChangesCompleted) {
      parserTelemetryState = "completed";
    } else if (run.status === "STALLED" || run.status === "PARTIAL") {
      parserTelemetryState = parsed > 0 ? "completed" : "pending";
    } else if (orchestrator.state === "completed") {
      parserTelemetryState = "active";
    } else {
      parserTelemetryState = "pending";
    }
  }

  const parserTelemetry: StageMetrics = {
    state: parserTelemetryState,
    progressLabel: parserTelemetryLabel,
    timestamp: run.lastEventAt,
  };

  // --- 4. Worker Persistence ---
  let workerPersistenceState: StageState;
  let workerPersistenceLabel: string | undefined;
  const wp = run.workerPersistence;
  const wpCompletedChunks = wp?.completedChunks ?? 0;
  const allWpChunksDone =
    wp != null &&
    totalExpectedChunks > 0 &&
    wpCompletedChunks >= totalExpectedChunks;
  const wpZeroBatchesDone =
    wp != null && allWpChunksDone && (wp.batchesSaved ?? 0) === 0;

  if (wp != null) {
    const inserted = wp.recordsInserted ?? 0;
    const updated = wp.recordsUpdated ?? 0;
    const unchanged = wp.recordsUnchanged ?? 0;
    const dbError = wp.recordsDbError ?? 0;
    const batchesSaved = wp.batchesSaved ?? 0;

    if (
      dbError > 0 &&
      (run.status === "STALLED" || run.status === "PARTIAL")
    ) {
      workerPersistenceState = "error";
    } else if (
      allWpChunksDone ||
      run.status === "COMPLETED" ||
      run.status === "PARTIAL"
    ) {
      workerPersistenceState = "completed";
    } else if (
      wpCompletedChunks > 0 ||
      (wp.recordsEvaluated ?? 0) > 0 ||
      parserTelemetry.state === "completed"
    ) {
      workerPersistenceState = "active";
    } else {
      workerPersistenceState = "pending";
    }

    if (
      batchesSaved === 0 &&
      unchanged > 0 &&
      inserted === 0 &&
      updated === 0
    ) {
      workerPersistenceLabel = `0 lotes · ${unchanged} sin cambios`;
    } else {
      workerPersistenceLabel = `${batchesSaved} ${batchesSaved === 1 ? "lote" : "lotes"} · ${inserted} nuevos · ${updated} act · ${unchanged} sin cambios`;
    }
  } else if (ptAllInvalid) {
    workerPersistenceState = "skipped";
    workerPersistenceLabel = "sin registros válidos";
  } else {
    if (isNoChangesCompleted) {
      workerPersistenceState = "completed";
      workerPersistenceLabel =
        expected > 0
          ? `0 lotes · ${expected} sin cambios`
          : "0 lotes (sin cambios)";
    } else if (run.status === "COMPLETED" || parsed > 0) {
      workerPersistenceState = "completed";
    } else if (parserTelemetry.state === "completed") {
      workerPersistenceState = "active";
    } else {
      workerPersistenceState = "pending";
    }
  }

  const workerPersistence: StageMetrics = {
    state: workerPersistenceState,
    progressLabel: workerPersistenceLabel,
    timestamp: run.lastEventAt,
  };

  // --- 5. Parser (worker-messaging-request) ---
  let parserState: StageState;
  if (ptAllInvalid) {
    parserState = "skipped";
  } else if (wpZeroBatchesDone) {
    parserState = "skipped";
  } else if (batchMode) {
    if (
      run.status === "COMPLETED" ||
      (parsed > 0 && (allExpectedChunksReceived(run) || responded >= parsed))
    ) {
      parserState = "completed";
    } else if (run.status === "STALLED") {
      parserState = parsed > 0 ? "error" : "pending";
    } else if (run.status === "PARTIAL") {
      parserState = parsed > 0 ? "completed" : "error";
    } else if (parsed > 0 || workerPersistence.state === "completed") {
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
  } else if (parsed > 0 || workerPersistence.state === "completed") {
    parserState = "active";
  } else {
    parserState = "pending";
  }

  let parserProgressLabel: string | undefined;
  if (ptAllInvalid) {
    parserProgressLabel = "0 lotes (formato inválido)";
  } else if (wpZeroBatchesDone || isNoChangesCompleted) {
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

  // --- 6. Response (worker-messaging-response) ---
  let responseState: StageState;
  if (ptAllInvalid || wpZeroBatchesDone || isNoChangesCompleted) {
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
  if (ptAllInvalid) {
    responseProgressLabel = "sin envío (formato inválido)";
  } else if (wpZeroBatchesDone || isNoChangesCompleted) {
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

  return {
    gcs,
    orchestrator,
    parserTelemetry,
    workerPersistence,
    parser,
    response,
  };
}
