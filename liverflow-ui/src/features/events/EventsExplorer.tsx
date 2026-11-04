import { useMemo, useState, useEffect } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { skipToken } from "@reduxjs/toolkit/query";
import {
  extractErrorMessage,
  isBadRequest,
  useGetEventsQuery,
} from "@/api/apiSlice";
import type { GetEventsParams, PipelineStage } from "@/api/types";
import { Card, CardAccentBar, CardBody, CardHeader, CardTitle } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { Pagination } from "@/components/ui/Pagination";
import { Spinner } from "@/components/ui/Spinner";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import { EventsFilters } from "./EventsFilters";
import { EventsTable } from "./EventsTable";

type FilterShape = Pick<
  GetEventsParams,
  "correlationId" | "listener" | "stage" | "from" | "to"
>;

const PAGE_SIZE = 25;

function hasAnyFilter(f: FilterShape): boolean {
  return Boolean(
    (f.correlationId && f.correlationId.trim()) ||
      (f.listener && f.listener.trim()) ||
      f.stage ||
      f.from ||
      f.to,
  );
}

export function EventsExplorer() {
  const [searchParams, setSearchParams] = useSearchParams();
  const [filters, setFilters] = useState<FilterShape>(() => ({
    correlationId: searchParams.get("correlationId") ?? undefined,
    listener: searchParams.get("listener") ?? undefined,
    stage: (searchParams.get("stage") as PipelineStage | null) ?? undefined,
    from: searchParams.get("from") ?? undefined,
    to: searchParams.get("to") ?? undefined,
  }));
  const [page, setPage] = useState(0);

  // Sincroniza los filtros con la URL (deep-link friendly).
  useEffect(() => {
    const params = new URLSearchParams();
    if (filters.correlationId) params.set("correlationId", filters.correlationId);
    if (filters.listener) params.set("listener", filters.listener);
    if (filters.stage) params.set("stage", filters.stage);
    if (filters.from) params.set("from", filters.from);
    if (filters.to) params.set("to", filters.to);
    setSearchParams(params, { replace: true });
  }, [filters, setSearchParams]);

  const canQuery = hasAnyFilter(filters);

  const query = useGetEventsQuery(
    canQuery ? { ...filters, page, pageSize: PAGE_SIZE } : skipToken,
  );

  useGlobalErrorToast({
    refetch: () => void query.refetch(),
    error: query.error,
    isError: query.isError,
  });

  const emptyFilters = useMemo<FilterShape>(
    () => ({
      correlationId: undefined,
      listener: undefined,
      stage: undefined,
      from: undefined,
      to: undefined,
    }),
    [],
  );

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center justify-between gap-3 text-xs text-foreground-muted">
        <div className="flex items-center gap-2">
          <Link to="/monitoring" className="text-primary hover:underline">
            ← Pipeline runs
          </Link>
          <span>/</span>
          <span className="font-mono text-foreground">Eventos crudos</span>
        </div>
        <Link
          to="/monitoring/dlq"
          className="rounded-lg border border-status-danger/40 bg-status-danger/10 px-3 py-1.5 font-semibold text-status-danger transition-colors hover:bg-status-danger/20"
        >
          Bandeja DLQ →
        </Link>
      </div>

      {/* HERO violet gradient — mismo patrón que RunsDashboard. */}
      <Card variant="hero" className="p-7">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div className="min-w-0">
            <span className="text-[11px] font-semibold uppercase tracking-widest text-white/90">
              liverflow · events
            </span>
            <h1 className="mt-1 text-3xl font-bold tracking-tight text-foreground-onPrimary">
              Eventos crudos
            </h1>
            <p className="mt-2 text-sm text-white/85">
              Explorador de la colección{" "}
              <code className="rounded bg-background-raised/25 backdrop-blur px-1.5 py-0.5 font-mono text-xs text-foreground-onPrimary">
                pipelineEvents
              </code>
              . Se requiere al menos un filtro.
            </p>
          </div>
          {canQuery && query.data && (
            <div className="text-right">
              <div className="text-[10px] font-semibold uppercase tracking-widest text-white/80">
                total events
              </div>
              <div className="mt-0.5 font-bold text-3xl tabular-nums text-foreground-onPrimary">
                {query.data.totalCount.toLocaleString()}
              </div>
            </div>
          )}
        </div>
      </Card>

      <Card variant="accent">
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Filtros</CardTitle>
          </div>
        </CardHeader>
        <CardBody>
          <EventsFilters
            value={filters}
            onChange={(next) => {
              setFilters(next);
              setPage(0);
            }}
            onReset={() => {
              setFilters(emptyFilters);
              setPage(0);
            }}
          />
        </CardBody>
      </Card>

      {!canQuery && (
        <Card>
          <CardBody>
            <EmptyState
              title="Introduce al menos un filtro para explorar eventos"
              description="correlationId, listener o stage (al menos uno). Los filtros from/to son adicionales."
            />
          </CardBody>
        </Card>
      )}

      {canQuery && query.isError && isBadRequest(query.error) && (
        <ErrorBanner
          title="Petición inválida"
          message={extractErrorMessage(query.error)}
        />
      )}

      {canQuery && (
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
            <div className="flex items-center justify-center py-12">
              <Spinner />
            </div>
          ) : query.data ? (
            query.data.items.length === 0 ? (
              <div className="px-4 pb-6">
                <EmptyState
                  title="Sin eventos para estos filtros"
                  description="Prueba con un rango de fechas distinto o verifica el correlationId."
                />
              </div>
            ) : (
              <>
                <EventsTable rows={query.data.items} />
                <Pagination
                  page={query.data.page}
                  pageSize={query.data.pageSize}
                  totalCount={query.data.totalCount}
                  onPageChange={setPage}
                />
              </>
            )
          ) : null}
        </Card>
      )}
    </div>
  );
}
