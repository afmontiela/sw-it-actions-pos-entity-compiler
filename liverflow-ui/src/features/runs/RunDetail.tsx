import { useState } from "react";
import { useNavigate, useParams, Link } from "react-router-dom";
import { clsx } from "clsx";
import {
  extractErrorMessage,
  isNotFound,
  useGetRunByIdQuery,
  useGetRunItemsQuery,
} from "@/api/apiSlice";
import { useRealtimeAwarePollingOptions } from "@/api/polling";
import { buildRunItemRoutePath } from "@/app/routes";
import type { PipelineItemResponse, PipelineRunResponse } from "@/api/types";
import { Card, CardAccentBar, CardBody, CardHeader, CardTitle } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { Pagination } from "@/components/ui/Pagination";
import { Spinner } from "@/components/ui/Spinner";
import { Table, type Column } from "@/components/ui/Table";
import { ItemStatusBadge, RunStatusBadge } from "@/components/ui/Badge";
import { NotFound } from "@/components/layout/NotFound";
import { PipelineDiagram } from "@/components/pipeline/PipelineDiagram";
import { Button } from "@/components/ui/Button";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import { computeStageStatus, isBatchEntity } from "@/utils/computeStageStatus";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";

const ITEMS_PAGE_SIZE = 25;

export function isNoChangesCompletedRun(run: PipelineRunResponse): boolean {
  const parsed = run.counters?.parsed ?? 0;
  const responded = run.counters?.responded ?? 0;
  return run.status === "COMPLETED" && parsed === 0 && responded === 0;
}

export function RunItemsEmptyState({ run }: { run: PipelineRunResponse }) {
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
  const correlationId = raw ?? "";
  const [itemsPage, setItemsPage] = useState(0);

  const pollingOpts = useRealtimeAwarePollingOptions();

  const runQuery = useGetRunByIdQuery(correlationId, {
    skip: !correlationId,
    ...pollingOpts,
  });

  const itemsQuery = useGetRunItemsQuery(
    { correlationId, page: itemsPage, pageSize: ITEMS_PAGE_SIZE },
    { skip: !correlationId },
  );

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

  const itemColumns: Column<PipelineItemResponse>[] = [
    {
      key: "fileName",
      header: "fileName",
      cell: (it) => (
        <span className="font-mono text-xs text-foreground">{it.fileName}</span>
      ),
    },
    {
      key: "status",
      header: "Status",
      cell: (it) => <ItemStatusBadge status={it.status} />,
    },
    {
      key: "responseCount",
      header: "Responses",
      cell: (it) => (
        <span className="font-mono text-xs text-foreground">
          {it.responseCount}
        </span>
      ),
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

  // KPIs grandes — reemplazan el card "Counters" chico con tiles memorables
  // estilo "friendly dashboard" (círculo violeta con icono + número grande).
  const counters = run.counters;
  const batchMode = isBatchEntity(run.entity);
  const noChangesCompleted = isNoChangesCompletedRun(run);
  const kpis: Array<{
    label: string;
    value: string;
    sub?: string;
    icon: string;
  }> = [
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
  ];

  // Mapea status del run a tono del hero (violet para activos, pink para
  // run que requiere atención, etc.). El hero principal siempre es violet;
  // el "Status" card es el acento pink si está terminado o la variante de
  // alerta si está stalled.
  const isStalled = run.status === "STALLED" || run.status === "PARTIAL";

  return (
    <div className="flex flex-col gap-6">
      <div>
        <Link
          to="/"
          className="inline-flex items-center gap-1.5 text-xs font-semibold text-foreground-muted transition-colors hover:text-primary"
        >
          ← Runs
        </Link>
      </div>

      {/* Hero section: Overview-style purple card + accent pink card al lado,
          emulando la composición de la referencia (Overview + Daily Jogging + My Jogging). */}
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

          {/* Métricas inline en el hero — como el "Total Time 748 Hr" de la referencia */}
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

        {/* Card del status — pink coral si todo bien, warning si stalled */}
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
            <div className="flex-1">
              <RunStatusBadge status={run.status} />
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

      {/* KPI tiles blancas con círculo violeta — como las bottom cards "Bicycle Drill" */}
      <div className="grid grid-cols-2 gap-5 lg:grid-cols-4">
        {kpis.map((k) => (
          <Card key={k.label}>
            <CardBody>
              <div className="flex items-start justify-between gap-3">
                <div
                  aria-hidden
                  className="flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-primary text-foreground-onPrimary text-lg shadow-soft"
                >
                  {k.icon}
                </div>
                <span className="text-[10px] font-semibold uppercase tracking-widest text-foreground-subtle">
                  {k.label}
                </span>
              </div>
              <div className="mt-4 font-bold text-3xl tabular-nums text-foreground">
                {k.value}
              </div>
              {k.sub && (
                <div className="mt-1 text-xs text-foreground-muted">{k.sub}</div>
              )}
            </CardBody>
          </Card>
        ))}
      </div>

      <Card variant="accent">
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Flujo de la pipeline</CardTitle>
          </div>
          <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
            4 stages
          </span>
        </CardHeader>
        <CardBody>
          <PipelineDiagram stages={stages} />
        </CardBody>
      </Card>

      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
        <Card>
          <CardHeader>
            <div className="flex items-center gap-3">
              <CardAccentBar />
              <CardTitle>Source</CardTitle>
            </div>
            <span className="rounded-full bg-primary-soft px-3 py-1 text-[11px] font-semibold uppercase tracking-wide text-primary">
              gcs upload
            </span>
          </CardHeader>
          <CardBody>
            <dl className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2.5 text-xs">
              <dt className="text-foreground-subtle uppercase tracking-wide">bucket</dt>
              <dd className="font-mono text-foreground">
                {run.source?.bucket ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">objectId</dt>
              <dd className="font-mono text-foreground break-all">
                {run.source?.objectId ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">size</dt>
              <dd className="font-mono text-foreground">
                {run.source?.size ?? "—"}
              </dd>
              <dt className="text-foreground-subtle uppercase tracking-wide">md5Hash</dt>
              <dd className="font-mono text-foreground break-all">
                {run.source?.md5Hash ?? "—"}
              </dd>
            </dl>
            {/*
              Deep-links a los 2 eventos crudos del source. Patrón:
              - CTA ghost habilitado si el pointer existe → navega a /events/{id}.
              - Deshabilitado + title tooltip si es null (legacy o aún no recibido).
              El icon ↗ lo marca como link "fuera del flujo principal".
            */}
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
            </div>
          </CardBody>
        </Card>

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

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Items</CardTitle>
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
