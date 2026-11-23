import { useMemo, useState } from "react";
import { useNavigate, useParams, Link } from "react-router-dom";
import { useDispatch } from "react-redux";
import { clsx } from "clsx";
import type { AppDispatch } from "@/app/store";
import {
  extractErrorMessage,
  isNotFound,
  useGetEventsQuery,
  useGetRunByIdQuery,
  useGetRunItemsQuery,
  useRepublishDlqEventMutation,
} from "@/api/apiSlice";
import { useRealtimeAwarePollingOptions } from "@/api/polling";
import { buildRunItemRoutePath } from "@/app/routes";
import type {
  PipelineEventResponse,
  PipelineItemResponse,
  PipelineRunErrorSample,
  PipelineRunResponse,
} from "@/api/types";
import {
  Card,
  CardAccentBar,
  CardBody,
  CardHeader,
  CardTitle,
} from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { Pagination } from "@/components/ui/Pagination";
import { Spinner } from "@/components/ui/Spinner";
import { Table, type Column } from "@/components/ui/Table";
import {
  Badge,
  ItemStatusBadge,
  RunStatusBadge,
} from "@/components/ui/Badge";
import { NotFound } from "@/components/layout/NotFound";
import { PipelineDiagram } from "@/components/pipeline/PipelineDiagram";
import { Button } from "@/components/ui/Button";
import {
  BatchExchangeMark,
  describeBatchExchange,
} from "@/features/runs/batchExchange";
import { ackForBatch, latestBatchAcks, overlayExchange } from "@/utils/batchAck";
import {
  DlqRepublishStatusBadge,
  getDeadLetterDeliveryCount,
  isDlqEventRepublished,
} from "@/features/dlq/DlqDashboard";
import { showToast } from "@/features/toast/toastSlice";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import {
  computeStageStatus,
  getTotalExpectedChunks,
  isBatchEntity,
} from "@/utils/computeStageStatus";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";

const ITEMS_PAGE_SIZE = 25;
const DLQ_EVENTS_PAGE_SIZE = 50;

export interface RunKpiTile {
  label: string;
  value: string;
  sub?: string;
  icon: string;
  tone?: "default" | "danger";
}

export function isNoChangesCompletedRun(run: PipelineRunResponse): boolean {
  const parsed = run.counters?.parsed ?? 0;
  const responded = run.counters?.responded ?? 0;
  return run.status === "COMPLETED" && parsed === 0 && responded === 0;
}

export function buildRunKpis(run: PipelineRunResponse): RunKpiTile[] {
  const counters = run.counters;
  const batchMode = isBatchEntity(run.entity);
  const noChangesCompleted = isNoChangesCompletedRun(run);
  const dlqCount = counters?.dlq ?? 0;

  return [
    {
      label: "Expected",
      value: counters?.expectedItems?.toString() ?? "—",
      sub: batchMode ? "líneas en archivo .dat" : "items en el run",
      icon: "📥",
    },
    {
      label: "Parsed",
      value: counters?.parsed?.toString() ?? "0",
      sub: noChangesCompleted
        ? "sin cambios (duplicados en BD)"
        : batchMode
          ? (counters?.parsed ?? 0) === 1
            ? "lote XML generado"
            : "lotes XML generados"
          : counters?.expectedItems
            ? `${Math.round(((counters.parsed ?? 0) / counters.expectedItems) * 100)}% de expected`
            : undefined,
      icon: "⚙️",
    },
    {
      label: "Responded",
      value: counters?.responded?.toString() ?? "0",
      sub: noChangesCompleted
        ? "envío omitido"
        : batchMode
          ? "lotes con ACK"
          : "mensajes con ack",
      icon: "📨",
    },
    {
      label: "Accepted",
      value: counters?.accepted?.toString() ?? "0",
      sub: noChangesCompleted
        ? "sin envío necesario"
        : batchMode
          ? "precios aceptados en Enactor"
          : counters?.expectedItems
            ? `${Math.round(((counters.accepted ?? 0) / counters.expectedItems) * 100)}% exitosos`
            : undefined,
      icon: "✅",
    },
    {
      label: "Mensajes en DLQ",
      value: dlqCount.toString(),
      sub:
        dlqCount > 0
          ? "requiere inspección o reenvío"
          : "sin mensajes en dead-letter",
      icon: "🚨",
      tone: dlqCount > 0 ? "danger" : "default",
    },
  ];
}

export function RunDlqAlertBanner({ dlqCount }: { dlqCount: number }) {
  if (dlqCount <= 0) return null;

  return (
    <div
      role="alert"
      data-testid="run-dlq-alert-banner"
      className="flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-status-danger/40 bg-status-danger/10 px-5 py-4 text-sm text-foreground"
    >
      <div className="flex items-start gap-3">
        <span aria-hidden className="text-xl">
          🚨
        </span>
        <div>
          <p className="font-semibold text-status-danger">
            Esta corrida tiene {dlqCount}{" "}
            {dlqCount === 1
              ? "mensaje desviado a la Dead-Letter Queue (DLQ)"
              : "mensajes desviados a la Dead-Letter Queue (DLQ)"}
          </p>
          <p className="mt-0.5 text-xs text-foreground-muted">
            Uno o más comandos agotaron el máximo de intentos de entrega en GCP
            Pub/Sub. Revisa la sección inferior para inspeccionar el diagnóstico
            o reenviar el mensaje al tópico principal.
          </p>
        </div>
      </div>
      <Link
        to="/monitoring/dlq"
        className="rounded-lg border border-status-danger/40 bg-background-raised px-3 py-1.5 text-xs font-semibold text-status-danger transition-colors hover:bg-status-danger/15"
      >
        Ir a bandeja DLQ →
      </Link>
    </div>
  );
}

export function RunControlCard({ run }: { run: PipelineRunResponse }) {
  const control = run.control;
  const isBigQuery = run.source?.type === "BIGQUERY_VIEW";
  const bq = run.source?.bigQuery;
  const isMismatch =
    run.status === "CONTROL_MISMATCH" ||
    control?.matches === false ||
    (control?.status != null && control.status.startsWith("ABORTED"));

  return (
    <Card
      className={clsx(isMismatch && "border-status-danger/40")}
      data-testid="run-control-card"
    >
      <CardHeader>
        <div className="flex items-center gap-3">
          <CardAccentBar />
          <CardTitle>Cifra Control y Origen</CardTitle>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <span className="rounded-full bg-primary-soft px-3 py-1 text-[11px] font-semibold uppercase tracking-wide text-primary">
            {isBigQuery ? "bigquery view" : "gcs upload"}
          </span>
          {control != null && (
            <Badge kind={isMismatch ? "danger" : "success"}>
              {isMismatch ? "Descuadre" : "Cuadre OK"}
            </Badge>
          )}
        </div>
      </CardHeader>
      <CardBody>
        <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2.5 text-xs">
          {isBigQuery ? (
            <>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                uri
              </dt>
              <dd className="font-mono text-foreground break-all">
                {run.source?.uri ??
                  (bq?.projectId && bq?.dataset && bq?.viewName
                    ? `${bq.projectId}.${bq.dataset}.${bq.viewName}`
                    : "—")}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                projectId
              </dt>
              <dd className="font-mono text-foreground">
                {bq?.projectId ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                dataset
              </dt>
              <dd className="font-mono text-foreground">
                {bq?.dataset ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                viewName
              </dt>
              <dd className="font-mono text-foreground">
                {bq?.viewName ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                jobId
              </dt>
              <dd className="font-mono text-foreground">
                {bq?.jobId ?? "—"}
              </dd>
            </>
          ) : (
            <>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                bucket
              </dt>
              <dd className="font-mono text-foreground">
                {run.source?.bucket ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                objectId
              </dt>
              <dd className="font-mono text-foreground break-all">
                {run.source?.objectId ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                size
              </dt>
              <dd className="font-mono text-foreground">
                {run.source?.size ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                md5Hash
              </dt>
              <dd className="font-mono text-foreground break-all">
                {run.source?.md5Hash ?? "—"}
              </dd>
            </>
          )}

          {control != null ? (
            <>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                cabecera control
              </dt>
              <dd className="font-mono text-foreground">
                {control.headerRaw ?? (isBigQuery ? "COUNT(*) BigQuery" : "—")}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                esperados (cabecera)
              </dt>
              <dd className="font-mono text-foreground">
                {control.expectedRecords?.toLocaleString() ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                físicos leídos
              </dt>
              <dd className="font-mono text-foreground">
                {control.physicalRecords?.toLocaleString() ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                diferencia
              </dt>
              <dd
                className={clsx(
                  "font-mono font-semibold",
                  (control.discrepancy ?? 0) !== 0
                    ? "text-status-danger"
                    : "text-status-success",
                )}
              >
                {control.discrepancy ?? 0}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                estado control
              </dt>
              <dd className="font-mono text-foreground">
                {control.status ?? "—"}
              </dd>
            </>
          ) : (
            <>
              <dt className="text-foreground-subtle uppercase tracking-wide">
                cifra control
              </dt>
              <dd className="text-xs text-foreground-muted">
                Sin evento de cifra control registrado para esta corrida
              </dd>
            </>
          )}
        </dl>

        <div className="mt-4 flex flex-wrap items-center gap-2 border-t border-border-contrast-soft pt-3">
          {run.source?.uploadEventId ? (
            <Link to={`/events/${run.source.uploadEventId}`}>
              <Button variant="ghost" size="sm">
                Ver payload de GCS ↗
              </Button>
            </Link>
          ) : (
            <Button
              variant="ghost"
              size="sm"
              disabled
              title="Evento del upload aún no recibido o run legacy"
            >
              Ver payload de GCS ↗
            </Button>
          )}
          {run.source?.orchestratorEventId ? (
            <Link to={`/events/${run.source.orchestratorEventId}`}>
              <Button variant="ghost" size="sm">
                Ver comando del orchestator ↗
              </Button>
            </Link>
          ) : (
            <Button
              variant="ghost"
              size="sm"
              disabled
              title="Comando del orchestator aún no recibido o run legacy"
            >
              Ver comando del orchestator ↗
            </Button>
          )}
          {control?.eventId && (
            <Link to={`/events/${control.eventId}`}>
              <Button variant="ghost" size="sm">
                Ver evento de control ↗
              </Button>
            </Link>
          )}
        </div>
      </CardBody>
    </Card>
  );
}

export function RunWorkerFunnelSection({ run }: { run: PipelineRunResponse }) {
  const pt = run.parserTelemetry;
  const wp = run.workerPersistence;

  if (!pt && !wp) return null;

  const totalExpectedChunks = getTotalExpectedChunks(run);
  const errorSamples: PipelineRunErrorSample[] = pt?.errorsSample ?? [];
  const effectiveInvalidFormat =
    pt != null
      ? Math.max(pt.recordsInvalidFormat ?? 0, errorSamples.length)
      : 0;
  const isInvalidSampleCapped =
    pt != null &&
    (pt.recordsInvalidFormat ?? 0) === 0 &&
    errorSamples.length >= 50;
  const effectiveRecordsRead =
    pt != null
      ? Math.max(
          pt.recordsRead ?? 0,
          (pt.recordsValidFormat ?? 0) +
            effectiveInvalidFormat +
            (pt.recordsFilteredOut ?? 0),
        )
      : 0;

  const errorColumns: Column<PipelineRunErrorSample>[] = [
    {
      key: "chunkIndex",
      header: "Chunk",
      cell: (err) => (
        <span className="font-mono text-xs text-foreground">
          {err.chunkIndex ?? "—"}
        </span>
      ),
    },
    {
      key: "line",
      header: "Línea",
      cell: (err) => (
        <span className="font-mono text-xs text-foreground">
          {err.line ?? err.lineNumber ?? "—"}
        </span>
      ),
    },
    {
      key: "errorCode",
      header: "Código",
      cell: (err) => (
        <Badge kind="danger">
          {err.errorCode ?? err.reasonCode ?? "ERROR"}
        </Badge>
      ),
    },
    {
      key: "message",
      header: "Mensaje",
      cell: (err) => (
        <span className="text-xs text-foreground">
          {err.message ?? err.reasonMessage ?? "—"}
        </span>
      ),
    },
    {
      key: "recordKey",
      header: "Preview / Llave",
      cell: (err) => (
        <span className="font-mono text-xs text-foreground-muted break-all">
          {err.recordKey ?? err.rawPreview ?? "—"}
        </span>
      ),
    },
  ];

  return (
    <Card data-testid="run-worker-funnel-section">
      <CardHeader>
        <div className="flex items-center gap-3">
          <CardAccentBar />
          <CardTitle>
            Telemetría del Parser y Persistencia del Worker
          </CardTitle>
        </div>
        <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
          embudo del worker
        </span>
      </CardHeader>
      <CardBody className="flex flex-col gap-6">
        <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
          {/* Sub-panel 1: Parser Telemetry */}
          <div className="rounded-xl border border-border-contrast-soft bg-background-sunken/50 p-4">
            <div className="flex items-center justify-between gap-2">
              <h3 className="text-xs font-bold uppercase tracking-wider text-foreground">
                🧪 Telemetría del Parser (Validación Formato)
              </h3>
              {pt && (
                <span className="font-mono text-xs text-foreground-muted">
                  Chunks: {pt.completedChunks ?? 0} / {totalExpectedChunks}
                </span>
              )}
            </div>
            {pt ? (
              <>
                <dl className="mt-3 grid grid-cols-2 gap-3 text-xs sm:grid-cols-4">
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Leídos
                    </dt>
                    <dd className="mt-1 font-mono text-sm font-bold text-foreground">
                      {isInvalidSampleCapped && (pt.recordsRead ?? 0) === 0
                        ? `≥${effectiveRecordsRead.toLocaleString()}`
                        : effectiveRecordsRead.toLocaleString()}
                    </dd>
                  </div>
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Formato Válido
                    </dt>
                    <dd className="mt-1 font-mono text-sm font-bold text-status-success">
                      {pt.recordsValidFormat?.toLocaleString() ?? "0"}
                    </dd>
                  </div>
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Formato Inválido
                    </dt>
                    <dd
                      className={clsx(
                        "mt-1 font-mono text-sm font-bold",
                        effectiveInvalidFormat > 0
                          ? "text-status-danger"
                          : "text-foreground",
                      )}
                    >
                      {isInvalidSampleCapped
                        ? `≥${effectiveInvalidFormat.toLocaleString()}`
                        : effectiveInvalidFormat.toLocaleString()}
                    </dd>
                  </div>
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Filtrados
                    </dt>
                    <dd className="mt-1 font-mono text-sm font-bold text-foreground">
                      {pt.recordsFilteredOut?.toLocaleString() ?? "0"}
                    </dd>
                  </div>
                </dl>
                {pt.eventIds && pt.eventIds.length > 0 && (
                  <div className="mt-3">
                    <Link
                      to={`/monitoring/runs/${encodeURIComponent(run.correlationId)}/worker-events#telemetry`}
                    >
                      <Button variant="ghost" size="sm">
                        Ver eventos de telemetría ({pt.eventIds.length}) →
                      </Button>
                    </Link>
                  </div>
                )}
              </>
            ) : (
              <p className="mt-3 text-xs text-foreground-subtle">
                Sin eventos de telemetría del parser registrados.
              </p>
            )}
          </div>

          {/* Sub-panel 2: Worker Persistence */}
          <div className="rounded-xl border border-border-contrast-soft bg-background-sunken/50 p-4">
            <div className="flex items-center justify-between gap-2">
              <h3 className="text-xs font-bold uppercase tracking-wider text-foreground">
                💾 Persistencia en MongoDB del Worker
              </h3>
              {wp && (
                <span className="font-mono text-xs text-foreground-muted">
                  Chunks: {wp.completedChunks ?? 0} / {totalExpectedChunks}
                </span>
              )}
            </div>
            {wp ? (
              <>
                <dl className="mt-3 grid grid-cols-2 gap-3 text-xs sm:grid-cols-3">
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Insertados (Nuevos)
                    </dt>
                    <dd className="mt-1 font-mono text-sm font-bold text-status-success">
                      {wp.recordsInserted?.toLocaleString() ?? "0"}
                    </dd>
                  </div>
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Actualizados
                    </dt>
                    <dd className="mt-1 font-mono text-sm font-bold text-primary">
                      {wp.recordsUpdated?.toLocaleString() ?? "0"}
                    </dd>
                  </div>
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Sin Cambios
                    </dt>
                    <dd className="mt-1 font-mono text-sm font-bold text-foreground">
                      {wp.recordsUnchanged?.toLocaleString() ?? "0"}
                    </dd>
                  </div>
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Lotes Guardados
                    </dt>
                    <dd className="mt-1 font-mono text-sm font-bold text-foreground">
                      {wp.batchesSaved?.toLocaleString() ?? "0"}
                    </dd>
                  </div>
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Errores BD
                    </dt>
                    <dd
                      className={clsx(
                        "mt-1 font-mono text-sm font-bold",
                        (wp.recordsDbError ?? 0) > 0
                          ? "text-status-danger"
                          : "text-foreground",
                      )}
                    >
                      {wp.recordsDbError?.toLocaleString() ?? "0"}
                    </dd>
                  </div>
                  <div className="rounded-lg bg-background-raised p-2.5">
                    <dt className="text-[10px] uppercase text-foreground-subtle">
                      Colecciones
                    </dt>
                    <dd className="mt-1 font-mono text-xs text-foreground">
                      {wp.stateCollection ?? "—"} / {wp.batchesCollection ?? "—"}
                    </dd>
                  </div>
                </dl>
                {wp.eventIds && wp.eventIds.length > 0 && (
                  <div className="mt-3">
                    <Link
                      to={`/monitoring/runs/${encodeURIComponent(run.correlationId)}/worker-events#persistence`}
                    >
                      <Button variant="ghost" size="sm">
                        Ver eventos de persistencia ({wp.eventIds.length}) →
                      </Button>
                    </Link>
                  </div>
                )}
              </>
            ) : (
              <p className="mt-3 text-xs text-foreground-subtle">
                Sin eventos de persistencia del worker registrados.
              </p>
            )}
          </div>
        </div>

        {errorSamples.length > 0 && (
          <div data-testid="parser-errors-sample-table">
            <h4 className="mb-2 text-xs font-bold uppercase tracking-wider text-status-danger">
              Muestra de errores de formato ({errorSamples.length})
            </h4>
            <Table
              columns={errorColumns}
              rows={errorSamples}
              getRowKey={(err) =>
                `${err.chunkIndex ?? 0}-${err.line ?? 0}-${err.recordKey ?? ""}-${err.errorCode ?? ""}`
              }
            />
          </div>
        )}
      </CardBody>
    </Card>
  );
}

export function RunDlqSection({
  dlqCount,
  events,
  isLoading,
  republishingEventId,
  onRepublish,
}: {
  dlqCount: number;
  events: PipelineEventResponse[];
  isLoading?: boolean;
  republishingEventId?: string | null;
  onRepublish?: (event: PipelineEventResponse) => void;
}) {
  if (dlqCount <= 0) return null;

  const columns: Column<PipelineEventResponse>[] = [
    {
      key: "messageId",
      header: "messageId",
      cell: (ev) => (
        <span className="font-mono text-xs text-foreground">{ev.messageId}</span>
      ),
    },
    {
      key: "publishTime",
      header: "Fecha / Hora",
      cell: (ev) => (
        <div className="flex flex-col text-xs">
          <span className="text-foreground">{formatRelative(ev.publishTime)}</span>
          <span className="text-foreground-subtle">{formatUtc(ev.publishTime)}</span>
        </div>
      ),
    },
    {
      key: "deliveryCount",
      header: "Intentos fallidos",
      cell: (ev) => {
        const count = getDeadLetterDeliveryCount(ev.attributes);
        return (
          <Badge kind={count === "—" ? "neutral" : "danger"}>
            {count === "—" ? "—" : `${count} intentos`}
          </Badge>
        );
      },
    },
    {
      key: "republishStatus",
      header: "Estado de reenvío",
      cell: (ev) => <DlqRepublishStatusBadge event={ev} />,
    },
    {
      key: "actions",
      header: "Acciones",
      cell: (ev) => {
        const isBusy = republishingEventId === ev.id;
        const republished = isDlqEventRepublished(ev);
        return (
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={isBusy}
              onClick={() => onRepublish?.(ev)}
              data-testid={`run-dlq-republish-btn-${ev.id}`}
              className="inline-flex items-center gap-1.5 rounded-lg bg-primary px-3 py-1.5 text-xs font-semibold text-foreground-onPrimary shadow-sm transition-colors hover:bg-primary-hover disabled:cursor-not-allowed disabled:opacity-50"
            >
              {isBusy
                ? "Reenviando…"
                : republished
                  ? "Volver a reenviar al tópico principal"
                  : "Reenviar al tópico principal"}
            </button>
            <Link
              to={`/monitoring/events/${encodeURIComponent(ev.id)}`}
              className="inline-flex items-center gap-1 rounded-lg border border-border-default bg-background-raised px-2.5 py-1.5 font-mono text-xs font-medium text-primary transition-colors hover:border-primary/40 hover:bg-primary-soft/40"
            >
              Ver evento ↗
            </Link>
          </div>
        );
      },
    },
  ];

  return (
    <Card
      className="border-status-danger/40"
      data-testid="run-dlq-section"
    >
      <CardHeader>
        <div className="flex items-center gap-3">
          <CardAccentBar />
          <CardTitle>Mensajes en Dead-Letter Queue (DLQ)</CardTitle>
        </div>
        <span className="rounded-full bg-status-danger/20 px-3 py-1 text-xs font-semibold text-status-danger">
          {dlqCount} en DLQ
        </span>
      </CardHeader>
      {isLoading ? (
        <div className="flex items-center justify-center py-10">
          <Spinner />
        </div>
      ) : (
        <Table
          columns={columns}
          rows={events}
          getRowKey={(ev) => ev.id}
          emptyState={
            <div className="px-4 pb-6">
              <EmptyState
                title="Cargando eventos DLQ de esta corrida"
                description="Los eventos en stage DLQ aparecerán aquí."
              />
            </div>
          }
        />
      )}
    </Card>
  );
}

export function RunItemsEmptyState({ run }: { run: PipelineRunResponse }) {
  if (run.status === "CONTROL_MISMATCH") {
    return (
      <div className="px-4 pb-6" data-testid="control-mismatch-items-notice">
        <EmptyState
          title="Corrida abortada por descuadre de cifra control"
          description="El orquestador detectó una discrepancia entre la cifra control esperada en la cabecera y el número de líneas físicas del archivo, por lo que abortó el envío de chunks al worker."
        />
      </div>
    );
  }
  const pt = run.parserTelemetry;
  const ptValid = pt?.recordsValidFormat ?? 0;
  const ptInvalid =
    pt != null
      ? Math.max(pt.recordsInvalidFormat ?? 0, pt.errorsSample?.length ?? 0)
      : 0;
  const parsed = run.counters?.parsed ?? 0;
  if (pt != null && ptValid === 0 && ptInvalid > 0 && parsed === 0) {
    return (
      <div className="px-4 pb-6" data-testid="all-invalid-format-items-notice">
        <EmptyState
          title="0 lotes emitidos (100% de registros con formato inválido)"
          description="El worker-parser rechazó todas las líneas evaluadas en memoria durante la etapa Parser Telemetry (0 registros con formato válido), por lo que se omitió la persistencia en MongoDB y no se generaron lotes XML hacia Estate Manager."
        />
      </div>
    );
  }
  if (isNoChangesCompletedRun(run)) {
    return (
      <div className="px-4 pb-6" data-testid="no-changes-items-notice">
        <EmptyState
          title="0 lotes emitidos (precios sin cambios en BD)"
          description="El worker-parser procesó las líneas del archivo y determinó que todos los precios ya se encontraban actualizados o duplicados en la base de datos, por lo que no fue necesario enviar lotes XML a Estate Manager."
        />
      </div>
    );
  }
  return (
    <div className="px-4 pb-6">
      <EmptyState
        title="Sin items todavía"
        description="El worker-parser aún no ha publicado XMLs para este run."
      />
    </div>
  );
}

export function RunDetail() {
  const { correlationId: raw } = useParams<{ correlationId: string }>();
  const navigate = useNavigate();
  const dispatch = useDispatch<AppDispatch>();
  const correlationId = raw ?? "";
  const [itemsPage, setItemsPage] = useState(0);
  const [republishingEventId, setRepublishingEventId] = useState<string | null>(
    null,
  );

  const pollingOpts = useRealtimeAwarePollingOptions();

  const runQuery = useGetRunByIdQuery(correlationId, {
    skip: !correlationId,
    ...pollingOpts,
  });

  const diagramItemsQuery = useGetRunItemsQuery(
    { correlationId, page: 0, pageSize: 200 },
    { skip: !correlationId, ...pollingOpts },
  );

  const responseEventsQuery = useGetEventsQuery(
    {
      correlationId,
      stage: "WORKER_MESSAGING_RESPONSE",
      page: 0,
      pageSize: 200,
    },
    { skip: !correlationId, ...pollingOpts },
  );

  const responseAcks = useMemo(
    () =>
      latestBatchAcks(
        (responseEventsQuery.data?.items ?? []).map((event) => ({
          fileName: event.fileName,
          payloadRaw: event.payloadRaw,
          attributes: event.attributes,
          publishTime: event.publishTime,
        })),
      ),
    [responseEventsQuery.data],
  );

  const itemsQuery = useGetRunItemsQuery(
    { correlationId, page: itemsPage, pageSize: ITEMS_PAGE_SIZE },
    { skip: !correlationId },
  );

  const dlqCount = runQuery.data?.counters?.dlq ?? 0;

  const dlqEventsQuery = useGetEventsQuery(
    {
      correlationId,
      stage: "DLQ",
      page: 0,
      pageSize: DLQ_EVENTS_PAGE_SIZE,
    },
    {
      skip: !correlationId || dlqCount <= 0,
      ...pollingOpts,
    },
  );

  const [republishDlqEvent] = useRepublishDlqEventMutation();

  useGlobalErrorToast({
    refetch: () => void runQuery.refetch(),
    error: runQuery.error,
    isError: runQuery.isError,
  });
  useGlobalErrorToast({
    refetch: () => void itemsQuery.refetch(),
    error: itemsQuery.error,
    isError: itemsQuery.isError,
  });

  async function handleRepublishDlqEvent(event: PipelineEventResponse) {
    setRepublishingEventId(event.id);
    try {
      const updated = await republishDlqEvent(event.id).unwrap();
      dispatch(
        showToast({
          kind: "success",
          message: `Mensaje reenviado al tópico principal (nuevo messageId: ${updated.republishedMessageId ?? "OK"}).`,
        }),
      );
    } catch (err) {
      dispatch(
        showToast({
          kind: "error",
          message: `Error al reenviar mensaje DLQ: ${extractErrorMessage(err)}`,
        }),
      );
    } finally {
      setRepublishingEventId(null);
    }
  }

  if (!correlationId) {
    return (
      <NotFound
        title="correlationId ausente"
        message="La URL no contiene un correlationId válido."
      />
    );
  }

  if (runQuery.isLoading) {
    return (
      <div className="flex items-center justify-center py-16">
        <Spinner />
      </div>
    );
  }

  if (runQuery.isError && isNotFound(runQuery.error)) {
    return (
      <NotFound
        title="Run no encontrado"
        message={extractErrorMessage(runQuery.error)}
      />
    );
  }

  if (!runQuery.data) {
    return (
      <ErrorBanner
        title="No se pudo cargar el run"
        message={extractErrorMessage(runQuery.error)}
      />
    );
  }

  const run = runQuery.data;
  const stages = computeStageStatus(run);
  const batchMode = isBatchEntity(run.entity);

  const itemColumns: Column<PipelineItemResponse>[] = [
    {
      key: "fileName",
      header: batchMode ? "Lote" : "Item",
      cell: (it) => (
        <span className="font-mono text-xs text-foreground">{it.fileName}</span>
      ),
    },
    {
      key: "request",
      header: "Request",
      cell: (it) => {
        const exchange = overlayExchange(
          describeBatchExchange(it),
          ackForBatch(responseAcks, it.fileName),
        );
        return (
          <BatchExchangeMark
            label={exchange.requestLabel}
            at={exchange.requestAt}
          />
        );
      },
    },
    {
      key: "response",
      header: "Response",
      cell: (it) => {
        const exchange = overlayExchange(
          describeBatchExchange(it),
          ackForBatch(responseAcks, it.fileName),
        );
        const detail =
          exchange.responseLabel === "Aceptado" &&
          exchange.acceptedCount != null &&
          exchange.acceptedCount > 0
            ? `${exchange.acceptedCount.toLocaleString()} aceptados`
            : exchange.responseLabel === "Rechazado"
              ? "Estate Manager no lo aceptó"
              : null;
        return (
          <BatchExchangeMark
            label={exchange.responseLabel}
            at={exchange.responseAt}
            detail={detail}
          />
        );
      },
    },
    {
      key: "status",
      header: "Status",
      cell: (it) => <ItemStatusBadge status={it.status} />,
    },
    {
      key: "updatedAt",
      header: "Actualizado",
      cell: (it) => (
        <div className="flex flex-col text-xs">
          <span className="text-foreground">{formatRelative(it.updatedAt)}</span>
          <span className="text-foreground-subtle">
            {formatUtc(it.updatedAt)}
          </span>
        </div>
      ),
    },
  ];

  const counters = run.counters;
  const kpis = buildRunKpis(run);

  const isStalled =
    run.status === "STALLED" ||
    run.status === "PARTIAL" ||
    run.status === "CONTROL_MISMATCH" ||
    dlqCount > 0;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <Link
          to="/monitoring"
          className="inline-flex items-center gap-1.5 text-xs font-semibold text-foreground-muted transition-colors hover:text-primary"
        >
          ← Runs
        </Link>
      </div>

      <RunDlqAlertBanner dlqCount={dlqCount} />

      <div className="grid grid-cols-1 gap-5 lg:grid-cols-[2fr_1fr]">
        {/* Hero principal violeta — "Overview" del run */}
        <Card variant="hero" className="p-7">
          <div className="flex flex-wrap items-start justify-between gap-4">
            <div className="min-w-0">
              <span className="text-[11px] font-semibold uppercase tracking-widest text-white/90">
                pipeline overview
              </span>
              <h1 className="mt-1 text-3xl font-bold tracking-tight text-foreground-onPrimary">
                {run.entity ?? "Pipeline run"}
              </h1>
              <div className="mt-1 font-mono text-xs text-white/80 break-all">
                {run.correlationId}
              </div>
            </div>
            {runQuery.isFetching && !runQuery.isLoading && (
              <div className="flex items-center gap-2 rounded-full bg-white/20 backdrop-blur border border-white/20 px-3 py-1.5 text-xs font-semibold text-foreground-onPrimary">
                <Spinner className="h-3 w-3 border-white/40 border-t-white" />
                actualizando
              </div>
            )}
          </div>

          <div className="mt-8 grid grid-cols-3 gap-6 border-t border-white/20 pt-5">
            <div>
              <div className="text-[10px] font-semibold uppercase tracking-widest text-white/80">
                {batchMode ? "líneas (.dat)" : "total items"}
              </div>
              <div className="mt-1 font-bold text-2xl tabular-nums text-foreground-onPrimary">
                {counters?.expectedItems?.toLocaleString() ?? "—"}
              </div>
            </div>
            <div>
              <div className="text-[10px] font-semibold uppercase tracking-widest text-white/80">
                {batchMode ? "lotes xml" : "parsed"}
              </div>
              <div className="mt-1 font-bold text-2xl tabular-nums text-foreground-onPrimary">
                {counters?.parsed?.toLocaleString() ?? "0"}
              </div>
            </div>
            <div>
              <div className="text-[10px] font-semibold uppercase tracking-widest text-white/80">
                {batchMode ? "precios ok" : "accepted"}
              </div>
              <div className="mt-1 font-bold text-2xl tabular-nums text-foreground-onPrimary">
                {counters?.accepted?.toLocaleString() ?? "0"}
              </div>
            </div>
          </div>
        </Card>

        {/* Card del status — pink coral si todo bien, warning si stalled o con DLQ */}
        <Card
          variant={isStalled ? "default" : "heroPink"}
          className={clsx("flex flex-col", isStalled && "border-status-warning/40")}
        >
          <CardBody className="flex flex-1 flex-col gap-4">
            <div className="flex items-start justify-between gap-3">
              <span
                className={clsx(
                  "text-[11px] font-semibold uppercase tracking-widest",
                  isStalled ? "text-status-warning" : "text-white/90",
                )}
              >
                run status
              </span>
              <div
                aria-hidden
                className={clsx(
                  "flex h-11 w-11 items-center justify-center rounded-2xl text-xl",
                  isStalled
                    ? "bg-status-warning/15 text-status-warning"
                    : "bg-white/25 text-foreground-onPrimary",
                )}
              >
                {isStalled ? "⚠️" : "🏃"}
              </div>
            </div>
            <div className="flex flex-1 flex-wrap items-center gap-2">
              <RunStatusBadge status={run.status} />
              {dlqCount > 0 && <Badge kind="danger">{dlqCount} DLQ</Badge>}
            </div>
            {run.lastEventAt && (
              <div
                className={clsx(
                  "border-t pt-3",
                  isStalled ? "border-border-contrast-soft" : "border-white/25",
                )}
              >
                <div
                  className={clsx(
                    "text-[10px] font-semibold uppercase tracking-widest",
                    isStalled ? "text-foreground-muted" : "text-white/85",
                  )}
                >
                  último evento
                </div>
                <div
                  className={clsx(
                    "mt-1 text-sm font-semibold",
                    isStalled ? "text-foreground" : "text-foreground-onPrimary",
                  )}
                >
                  {formatRelative(run.lastEventAt)}
                </div>
              </div>
            )}
          </CardBody>
        </Card>
      </div>

      {/* KPI tiles blancas con círculo violeta (o alerta roja para DLQ > 0) */}
      <div className="grid grid-cols-2 gap-5 lg:grid-cols-5">
        {kpis.map((k) => (
          <Card
            key={k.label}
            className={clsx(k.tone === "danger" && "border-status-danger/40")}
          >
            <CardBody>
              <div className="flex items-start justify-between gap-3">
                <div
                  aria-hidden
                  className={clsx(
                    "flex h-11 w-11 items-center justify-center rounded-2xl text-lg shadow-soft",
                    k.tone === "danger"
                      ? "bg-status-danger/20 text-status-danger"
                      : "bg-gradient-primary text-foreground-onPrimary",
                  )}
                >
                  {k.icon}
                </div>
                <span className="text-[10px] font-semibold uppercase tracking-widest text-foreground-subtle">
                  {k.label}
                </span>
              </div>
              <div
                className={clsx(
                  "mt-4 font-bold text-3xl tabular-nums",
                  k.tone === "danger"
                    ? "text-status-danger"
                    : "text-foreground",
                )}
              >
                {k.value}
              </div>
              {k.sub && (
                <div className="mt-1 text-xs text-foreground-muted">{k.sub}</div>
              )}
            </CardBody>
          </Card>
        ))}
      </div>

      <RunDlqSection
        dlqCount={dlqCount}
        events={dlqEventsQuery.data?.items ?? []}
        isLoading={dlqEventsQuery.isLoading}
        republishingEventId={republishingEventId}
        onRepublish={(ev) => void handleRepublishDlqEvent(ev)}
      />

      <Card variant="accent">
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Flujo de la pipeline</CardTitle>
          </div>
          <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
            Worker Parser · Worker Messaging
          </span>
        </CardHeader>
        <CardBody>
          <PipelineDiagram
            stages={stages}
            run={run}
            items={diagramItemsQuery.data?.items ?? []}
            responseAcks={responseAcks}
          />
        </CardBody>
      </Card>

      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
        <RunControlCard run={run} />

        <Card>
          <CardHeader>
            <div className="flex items-center gap-3">
              <CardAccentBar />
              <CardTitle>Timestamps</CardTitle>
            </div>
            <span className="rounded-full bg-primary-soft px-3 py-1 text-[11px] font-semibold uppercase tracking-wide text-primary">
              utc
            </span>
          </CardHeader>
          <CardBody>
            <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2.5 text-xs">
              <dt className="text-foreground-subtle uppercase tracking-wide">uploaded</dt>
              <dd className="text-foreground">{formatUtc(run.uploadedAt)}</dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">dispatched</dt>
              <dd className="text-foreground">
                {formatUtc(run.dispatchedAt)}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">last event</dt>
              <dd className="text-foreground">{formatUtc(run.lastEventAt)}</dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">completed</dt>
              <dd className="text-foreground">{formatUtc(run.completedAt)}</dd>
            </dl>
          </CardBody>
        </Card>
      </div>

      <RunWorkerFunnelSection run={run} />

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <div className="flex flex-col">
              <CardTitle>{batchMode ? "Lotes" : "Items"}</CardTitle>
              <span className="text-[11px] text-foreground-subtle">
                Cuándo salió cada envío y si ya fue aceptado
              </span>
            </div>
          </div>
          <div className="flex items-center gap-3">
            {itemsQuery.data && (
              <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
                {itemsQuery.data.totalCount.toLocaleString()} total
              </span>
            )}
            <Link to={`/events?correlationId=${encodeURIComponent(run.correlationId)}`}>
              <Button variant="ghost" size="sm">
                Ver eventos crudos
              </Button>
            </Link>
          </div>
        </CardHeader>

        {itemsQuery.isLoading ? (
          <div className="flex items-center justify-center py-12">
            <Spinner />
          </div>
        ) : itemsQuery.data ? (
          <>
            <Table
              columns={itemColumns}
              rows={itemsQuery.data.items}
              getRowKey={(it) => it.fileName}
              onRowClick={(it) =>
                navigate(buildRunItemRoutePath(run.correlationId, it.fileName))
              }
              emptyState={<RunItemsEmptyState run={run} />}
            />
            {itemsQuery.data.items.length > 0 && (
              <Pagination
                page={itemsQuery.data.page}
                pageSize={itemsQuery.data.pageSize}
                totalCount={itemsQuery.data.totalCount}
                onPageChange={setItemsPage}
              />
            )}
          </>
        ) : (
          <div className="px-4 pb-6">
            <ErrorBanner
              message={extractErrorMessage(itemsQuery.error)}
              title="No se pudieron cargar los items"
            />
          </div>
        )}
      </Card>
    </div>
  );
}
