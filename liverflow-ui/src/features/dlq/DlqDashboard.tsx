import { useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { useDispatch, useSelector } from "react-redux";
import type { AppDispatch } from "@/app/store";
import {
  extractErrorMessage,
  isBadRequest,
  useGetEventsQuery,
  useRepublishDlqEventMutation,
} from "@/api/apiSlice";
import { useRealtimeAwarePollingOptions } from "@/api/polling";
import type { PipelineEventResponse } from "@/api/types";
import { Badge } from "@/components/ui/Badge";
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
  selectIsFallbackActive,
  selectIsRealtimeConnected,
} from "@/features/realtime/realtimeSlice";
import { showToast } from "@/features/toast/toastSlice";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";

const PAGE_SIZE = 25;

export const DLQ_LISTENERS = ["orchestrator-prices-dlq"] as const;

export type DlqRepublishStatusFilter = "ALL" | "PENDING" | "REPUBLISHED";

export function isDlqEventRepublished(
  event: Pick<PipelineEventResponse, "republishCount" | "republishedAt">,
): boolean {
  return (event.republishCount ?? 0) > 0 || Boolean(event.republishedAt);
}

export function filterDlqEventsByRepublishStatus(
  events: PipelineEventResponse[],
  filter: DlqRepublishStatusFilter,
): PipelineEventResponse[] {
  if (filter === "ALL") return events;
  if (filter === "REPUBLISHED") {
    return events.filter((ev) => isDlqEventRepublished(ev));
  }
  return events.filter((ev) => !isDlqEventRepublished(ev));
}

export function getDeadLetterDeliveryCount(
  attributes: Record<string, string> | undefined | null,
): string {
  return attributes?.CloudPubSubDeadLetterSourceDeliveryCount ?? "—";
}

export function getDeadLetterSourceSubscription(
  attributes: Record<string, string> | undefined | null,
): string {
  return attributes?.CloudPubSubDeadLetterSourceSubscription ?? "—";
}

export function DlqRepublishStatusBadge({
  event,
}: {
  event: Pick<
    PipelineEventResponse,
    "republishCount" | "republishedAt" | "republishedMessageId"
  >;
}) {
  const republished = isDlqEventRepublished(event);
  const count = event.republishCount ?? (republished ? 1 : 0);

  if (!republished) {
    return <Badge kind="warning">Pendiente</Badge>;
  }

  return (
    <div className="flex flex-col gap-0.5">
      <div>
        <Badge kind="success">Reenviado ({count})</Badge>
      </div>
      {event.republishedAt && (
        <span className="text-[11px] text-foreground-subtle">
          {formatRelative(event.republishedAt)}
        </span>
      )}
    </div>
  );
}

export function DlqEventsTable({
  rows,
  republishingEventId,
  onRepublish,
}: {
  rows: PipelineEventResponse[];
  republishingEventId?: string | null;
  onRepublish?: (event: PipelineEventResponse) => void;
}) {
  const columns: Column<PipelineEventResponse>[] = [
    {
      key: "publishTime",
      header: "Fecha / Hora",
      cell: (r) => (
        <div className="flex flex-col text-xs">
          <span className="text-foreground">{formatRelative(r.publishTime)}</span>
          <span className="text-foreground-subtle">{formatUtc(r.publishTime)}</span>
        </div>
      ),
    },
    {
      key: "listener",
      header: "Listener DLQ",
      cell: (r) => (
        <span className="font-mono text-xs text-foreground">{r.listener}</span>
      ),
    },
    {
      key: "correlationId",
      header: "correlationId",
      cell: (r) =>
        r.correlationId ? (
          <Link
            to={`/monitoring/runs/${encodeURIComponent(r.correlationId)}`}
            onClick={(e) => e.stopPropagation()}
            className="font-mono text-xs font-medium text-primary hover:underline"
          >
            {r.correlationId}
          </Link>
        ) : (
          <span className="text-foreground-subtle">—</span>
        ),
    },
    {
      key: "deliveryCount",
      header: "Intentos de entrega",
      cell: (r) => {
        const count = getDeadLetterDeliveryCount(r.attributes);
        return (
          <Badge kind={count === "—" ? "neutral" : "danger"}>
            {count === "—" ? "—" : `${count} intentos`}
          </Badge>
        );
      },
    },
    {
      key: "sourceSubscription",
      header: "Suscripción origen",
      cell: (r) => (
        <span
          className="block max-w-[220px] truncate font-mono text-xs text-foreground-muted"
          title={getDeadLetterSourceSubscription(r.attributes)}
        >
          {getDeadLetterSourceSubscription(r.attributes)}
        </span>
      ),
    },
    {
      key: "republishStatus",
      header: "Estado de reenvío",
      cell: (r) => <DlqRepublishStatusBadge event={r} />,
    },
    {
      key: "actions",
      header: "Acciones",
      cell: (r) => {
        const isBusy = republishingEventId === r.id;
        const republished = isDlqEventRepublished(r);
        return (
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              disabled={isBusy}
              onClick={(e) => {
                e.stopPropagation();
                onRepublish?.(r);
              }}
              data-testid={`dlq-republish-btn-${r.id}`}
              className="inline-flex items-center gap-1.5 rounded-lg bg-primary px-3 py-1.5 text-xs font-semibold text-foreground-onPrimary shadow-sm transition-colors hover:bg-primary-hover disabled:cursor-not-allowed disabled:opacity-50"
            >
              {isBusy
                ? "Reenviando…"
                : republished
                  ? "Volver a reenviar"
                  : "Reenviar"}
            </button>
            <Link
              to={`/monitoring/events/${encodeURIComponent(r.id)}`}
              onClick={(e) => e.stopPropagation()}
              className="inline-flex items-center gap-1 rounded-lg border border-border-default bg-background-raised px-2.5 py-1.5 font-mono text-xs font-medium text-primary transition-colors hover:border-primary/40 hover:bg-primary-soft/40"
            >
              Detalle →
            </Link>
          </div>
        );
      },
    },
  ];

  return (
    <Table
      columns={columns}
      rows={rows}
      getRowKey={(r) => r.id}
      emptyState={
        <div className="px-4 pb-6">
          <EmptyState
            title="Sin mensajes en Dead-Letter Queue"
            description="No se encontraron eventos en stage DLQ que coincidan con los filtros seleccionados."
          />
        </div>
      }
    />
  );
}

const inputClasses =
  "rounded-lg border border-border-default bg-background-raised px-3 py-2 text-xs text-foreground placeholder:text-foreground-subtle focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/20 transition-colors";

const labelClasses =
  "flex flex-col gap-1.5 text-[11px] font-semibold uppercase tracking-wider text-foreground-muted";

export function DlqDashboard() {
  const dispatch = useDispatch<AppDispatch>();
  const [correlationId, setCorrelationId] = useState("");
  const [listener, setListener] = useState("");
  const [republishFilter, setRepublishFilter] =
    useState<DlqRepublishStatusFilter>("ALL");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const [page, setPage] = useState(0);
  const [republishingEventId, setRepublishingEventId] = useState<string | null>(
    null,
  );

  const pollingOpts = useRealtimeAwarePollingOptions();
  const query = useGetEventsQuery(
    {
      stage: "DLQ",
      correlationId: correlationId.trim() || undefined,
      listener: listener || undefined,
      from: from || undefined,
      to: to || undefined,
      page,
      pageSize: PAGE_SIZE,
    },
    pollingOpts,
  );

  const [republishDlqEvent] = useRepublishDlqEventMutation();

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

  const filteredItems = useMemo(
    () =>
      filterDlqEventsByRepublishStatus(
        query.data?.items ?? [],
        republishFilter,
      ),
    [query.data?.items, republishFilter],
  );

  async function handleRepublish(event: PipelineEventResponse) {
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

  const totalCount = query.data?.totalCount ?? 0;

  return (
    <div className="flex flex-col gap-6" data-testid="dlq-dashboard">
      <div className="flex flex-wrap items-center justify-between gap-3 text-xs text-foreground-muted">
        <div className="flex items-center gap-2">
          <Link to="/monitoring" className="text-primary hover:underline">
            ← Pipeline runs
          </Link>
          <span>/</span>
          <span className="font-mono text-foreground">Dead-Letter Queue (DLQ)</span>
        </div>
        <Link
          to="/monitoring/events?stage=DLQ"
          className="font-medium text-primary hover:underline"
        >
          Ver en Explorador de eventos →
        </Link>
      </div>

      <Card variant="hero" className="p-7">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <span className="text-[11px] font-semibold uppercase tracking-widest text-white/90">
              liverflow · dead-letter queue
            </span>
            <h1 className="mt-1 text-3xl font-bold tracking-tight text-foreground-onPrimary">
              Bandeja de mensajes DLQ
            </h1>
            <p className="mt-2 text-sm text-white/85">
              Mensajes aislados tras agotar reintentos de entrega en GCP Pub/Sub.
              Inspecciona el diagnóstico o reenvíalos al tópico principal.{" "}
              <span data-testid="dlq-refresh-mode-indicator">
                {refreshModeText}
              </span>
              .
            </p>
          </div>
          <div className="flex flex-col items-end gap-3">
            {query.isFetching && !query.isLoading && (
              <div
                className="flex items-center gap-2 rounded-full border border-white/20 bg-white/20 px-3 py-1.5 text-xs font-semibold text-foreground-onPrimary backdrop-blur"
                aria-live="polite"
              >
                <Spinner className="h-3 w-3 border-white/40 border-t-white" />
                actualizando
              </div>
            )}
            {query.data && (
              <div className="text-right">
                <div className="text-[10px] font-semibold uppercase tracking-widest text-white/80">
                  mensajes en DLQ
                </div>
                <div className="mt-0.5 text-3xl font-bold tabular-nums text-foreground-onPrimary">
                  {totalCount.toLocaleString()}
                </div>
              </div>
            )}
          </div>
        </div>
      </Card>

      <Card variant="accent">
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Filtros DLQ</CardTitle>
          </div>
        </CardHeader>
        <CardBody>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-5">
            <label className={labelClasses}>
              correlationId
              <input
                type="text"
                placeholder="UUID exacto"
                value={correlationId}
                onChange={(e) => {
                  setCorrelationId(e.target.value);
                  setPage(0);
                }}
                className={`${inputClasses} font-mono`}
              />
            </label>

            <label className={labelClasses}>
              Listener DLQ
              <select
                value={listener}
                onChange={(e) => {
                  setListener(e.target.value);
                  setPage(0);
                }}
                className={inputClasses}
              >
                <option value="">Todos los listeners DLQ</option>
                {DLQ_LISTENERS.map((l) => (
                  <option key={l} value={l}>
                    {l}
                  </option>
                ))}
              </select>
            </label>

            <label className={labelClasses}>
              Estado de reenvío
              <select
                value={republishFilter}
                onChange={(e) =>
                  setRepublishFilter(
                    e.target.value as DlqRepublishStatusFilter,
                  )
                }
                className={inputClasses}
              >
                <option value="ALL">Todos</option>
                <option value="PENDING">Pendientes de reenvío</option>
                <option value="REPUBLISHED">Reenviados</option>
              </select>
            </label>

            <label className={labelClasses}>
              Desde (UTC)
              <input
                type="datetime-local"
                value={from ? from.slice(0, 16) : ""}
                onChange={(e) => {
                  setFrom(
                    e.target.value ? new Date(e.target.value).toISOString() : "",
                  );
                  setPage(0);
                }}
                className={inputClasses}
              />
            </label>

            <label className={labelClasses}>
              Hasta (UTC)
              <input
                type="datetime-local"
                value={to ? to.slice(0, 16) : ""}
                onChange={(e) => {
                  setTo(
                    e.target.value ? new Date(e.target.value).toISOString() : "",
                  );
                  setPage(0);
                }}
                className={inputClasses}
              />
            </label>
          </div>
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
            <CardTitle>Mensajes en Dead-Letter Queue</CardTitle>
          </div>
          {query.data && (
            <span className="rounded-full bg-status-danger/20 px-3 py-1 text-xs font-semibold text-status-danger">
              {filteredItems.length.toLocaleString()} mostrados ·{" "}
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
            <DlqEventsTable
              rows={filteredItems}
              republishingEventId={republishingEventId}
              onRepublish={(ev) => void handleRepublish(ev)}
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
