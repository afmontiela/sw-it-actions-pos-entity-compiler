import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import { useSelector } from "react-redux";
import { useGetRunsQuery } from "@/api/apiSlice";
import { useRealtimeAwarePollingOptions } from "@/api/polling";
import {
  selectIsFallbackActive,
  selectIsRealtimeConnected,
} from "@/features/realtime/realtimeSlice";
import { extractErrorMessage, isBadRequest } from "@/api/apiSlice";
import type { GetRunsParams, PipelineRunResponse } from "@/api/types";
import { Card, CardAccentBar, CardBody, CardHeader, CardTitle } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { Pagination } from "@/components/ui/Pagination";
import { Spinner } from "@/components/ui/Spinner";
import { Table, type Column } from "@/components/ui/Table";
import { Badge, RunStatusBadge } from "@/components/ui/Badge";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import { isBatchEntity } from "@/utils/computeStageStatus";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";
import { RunsFilters } from "./RunsFilters";

const PAGE_SIZE = 25;

export function RunsDashboard() {
  const navigate = useNavigate();
  const [filters, setFilters] = useState<GetRunsParams>({});
  const [page, setPage] = useState(0);

  const pollingOpts = useRealtimeAwarePollingOptions();
  const query = useGetRunsQuery(
    { ...filters, page, pageSize: PAGE_SIZE },
    pollingOpts,
  );

  const realtimeConnected = useSelector(selectIsRealtimeConnected);
  const fallbackActive = useSelector(selectIsFallbackActive);
  const refreshModeText = realtimeConnected
    ? "Actualizaciones en vivo"
    : fallbackActive
      ? "Polling automático cada 5s"
      : "Reconectando…";

  useGlobalErrorToast({
    refetch: () => void query.refetch(),
    error: query.error,
    isError: query.isError,
  });

  const columns: Column<PipelineRunResponse>[] = [
    {
      key: "correlationId",
      header: "correlationId",
      cell: (r) => (
        <span className="font-mono text-xs text-foreground">
          {r.correlationId}
        </span>
      ),
    },
    {
      key: "entity",
      header: "Entity",
      cell: (r) => r.entity ?? "—",
    },
    {
      key: "status",
      header: "Status",
      cell: (r) => {
        const dlqCount = r.counters?.dlq ?? 0;
        return (
          <div className="flex flex-wrap items-center gap-1.5">
            <RunStatusBadge status={r.status} />
            {dlqCount > 0 && (
              <Badge kind="danger">{dlqCount} DLQ</Badge>
            )}
          </div>
        );
      },
    },
    {
      key: "counters",
      header: "Progreso",
      cell: (r) => {
        if (r.status === "CONTROL_MISMATCH") {
          const phys = r.control?.physicalRecords ?? 0;
          const exp = r.control?.expectedRecords ?? "?";
          return (
            <span className="font-mono text-xs font-semibold text-status-danger">
              {phys} / {exp} (descuadre)
            </span>
          );
        }
        const c = r.counters;
        if (!c) return <span className="text-foreground-subtle">—</span>;
        const parsed = c.parsed ?? 0;
        const responded = c.responded ?? 0;
        const expected = c.expectedItems ?? 0;
        const accepted = c.accepted ?? 0;
        const batchMode = isBatchEntity(r.entity);

        if (batchMode) {
          const batchPct = parsed > 0 ? Math.min(100, (responded / parsed) * 100) : 0;
          const batchAcceptedPct =
            r.status === "COMPLETED" || (parsed > 0 && responded >= parsed && accepted > 0)
              ? 100
              : batchPct;
          return (
            <div className="flex min-w-[180px] flex-col gap-1.5">
              <div className="flex items-baseline justify-between text-[11px]">
                <span className="font-mono font-semibold text-foreground">
                  {parsed} {parsed === 1 ? "lote" : "lotes"}
                  {accepted > 0 ? (
                    <span className="text-foreground-subtle"> · {accepted} ok</span>
                  ) : expected > 0 ? (
                    <span className="text-foreground-subtle"> · {expected} lín.</span>
                  ) : null}
                </span>
                <span className="text-[10px] uppercase tracking-wider text-status-success font-semibold">
                  {parsed > 0 ? `${Math.round(batchAcceptedPct)}%` : "—"}
                </span>
              </div>
              {parsed > 0 && (
                <div className="h-2 w-full overflow-hidden rounded-full bg-background-sunken">
                  <div className="flex h-full">
                    <div
                      className="h-full bg-status-success rounded-full"
                      style={{ width: `${batchAcceptedPct}%` }}
                      aria-label={`${accepted} accepted`}
                    />
                    <div
                      className="h-full bg-primary/70"
                      style={{ width: `${Math.max(0, 100 - batchAcceptedPct)}%` }}
                      aria-label={`${Math.max(0, parsed - responded)} lotes pendientes`}
                    />
                  </div>
                </div>
              )}
            </div>
          );
        }

        const pct = expected > 0 ? Math.min(100, (parsed / expected) * 100) : 0;
        const acceptedPct = expected > 0 ? Math.min(100, (accepted / expected) * 100) : 0;
        return (
          <div className="flex min-w-[180px] flex-col gap-1.5">
            <div className="flex items-baseline justify-between text-[11px]">
              <span className="font-mono font-semibold text-foreground">
                {parsed}
                {expected ? <span className="text-foreground-subtle"> / {expected}</span> : null}
              </span>
              <span className="text-[10px] uppercase tracking-wider text-status-success font-semibold">
                {expected > 0 ? `${Math.round(acceptedPct)}%` : "—"}
              </span>
            </div>
            {expected > 0 && (
              // Barra de progreso: segmento verde = accepted, violeta = parsed-pendiente.
              // Track light-neutral sobre fondo claro.
              <div className="h-2 w-full overflow-hidden rounded-full bg-background-sunken">
                <div className="flex h-full">
                  <div
                    className="h-full bg-status-success rounded-full"
                    style={{ width: `${acceptedPct}%` }}
                    aria-label={`${accepted} accepted`}
                  />
                  <div
                    className="h-full bg-primary/70"
                    style={{ width: `${Math.max(0, pct - acceptedPct)}%` }}
                    aria-label={`${parsed - accepted} parsed pendientes`}
                  />
                </div>
              </div>
            )}
          </div>
        );
      },
    },
    {
      key: "lastEventAt",
      header: "Último evento",
      cell: (r) => (
        <div className="flex flex-col text-xs">
          <span className="text-foreground">
            {formatRelative(r.lastEventAt)}
          </span>
          <span className="text-foreground-subtle">
            {formatUtc(r.lastEventAt)}
          </span>
        </div>
      ),
    },
  ];

  const totalCount = query.data?.totalCount ?? 0;

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-end gap-3 text-xs">
        <Link
          to="/monitoring/events"
          className="rounded-lg border border-border-default bg-background-raised px-3 py-1.5 font-medium text-foreground-muted transition-colors hover:border-primary/40 hover:text-primary"
        >
          Explorador de eventos →
        </Link>
        <Link
          to="/monitoring/dlq"
          className="rounded-lg border border-status-danger/40 bg-status-danger/10 px-3 py-1.5 font-semibold text-status-danger transition-colors hover:bg-status-danger/20"
        >
          Bandeja DLQ →
        </Link>
      </div>

      {/* HERO violet — contenedor del título + total count. Impacto visual
          dominante en el top-fold (patrón del dashboard de referencia). */}
      <Card variant="hero" className="p-7">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <span className="text-[11px] font-semibold uppercase tracking-widest text-white/90">
              liverflow · pipeline
            </span>
            <h1 className="mt-1 text-3xl font-bold tracking-tight text-foreground-onPrimary">
              Pipeline runs
            </h1>
            <p className="mt-2 text-sm text-white/85">
              Trazabilidad end-to-end por correlationId.{" "}
              <span data-testid="refresh-mode-indicator">{refreshModeText}</span>.
            </p>
          </div>
          <div className="flex flex-col items-end gap-3">
            {query.isFetching && !query.isLoading && (
              <div
                className="flex items-center gap-2 rounded-full bg-white/20 backdrop-blur px-3 py-1.5 text-xs font-semibold text-foreground-onPrimary border border-white/20"
                aria-live="polite"
              >
                <Spinner className="h-3 w-3 border-white/40 border-t-white" />
                actualizando
              </div>
            )}
            {query.data && (
              <div className="text-right">
                <div className="text-[10px] font-semibold uppercase tracking-widest text-white/80">
                  total runs
                </div>
                <div className="mt-0.5 font-bold text-3xl tabular-nums text-foreground-onPrimary">
                  {totalCount.toLocaleString()}
                </div>
              </div>
            )}
          </div>
        </div>
      </Card>

      {/* FILTROS — card con barra violet a la izquierda del header
          para marcarlo como "sección de controles". */}
      <Card variant="accent">
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Filtros</CardTitle>
          </div>
        </CardHeader>
        <CardBody>
          <RunsFilters
            value={filters}
            onChange={(next) => {
              setFilters(next);
              setPage(0);
            }}
          />
        </CardBody>
      </Card>

      {query.isError && isBadRequest(query.error) && (
        <ErrorBanner
          title="Parámetro inválido"
          message={extractErrorMessage(query.error)}
          onDismiss={() => void query.refetch()}
        />
      )}

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Resultados</CardTitle>
          </div>
          {query.data && (
            <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
              {query.data.totalCount.toLocaleString()} total
            </span>
          )}
        </CardHeader>

        {query.isLoading ? (
          <div className="flex items-center justify-center py-16">
            <Spinner />
          </div>
        ) : query.data ? (
          <>
            <Table
              columns={columns}
              rows={query.data.items}
              getRowKey={(r) => r.correlationId}
              onRowClick={(r) =>
                navigate(`/runs/${encodeURIComponent(r.correlationId)}`)
              }
              emptyState={
                <div className="px-4 pb-6">
                  <EmptyState
                    title="No hay runs que coincidan con los filtros"
                    description="Ajusta los filtros o espera a que la pipeline procese un nuevo upload."
                  />
                </div>
              }
            />
            {query.data.items.length > 0 && (
              <Pagination
                page={query.data.page}
                pageSize={query.data.pageSize}
                totalCount={query.data.totalCount}
                onPageChange={setPage}
              />
            )}
          </>
        ) : (
          <div className="px-4 pb-6">
            <EmptyState title="Sin datos" />
          </div>
        )}
      </Card>
    </div>
  );
}
