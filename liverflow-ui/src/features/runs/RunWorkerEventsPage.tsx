import { useEffect, useState } from "react";
import { Link, useParams } from "react-router-dom";
import {
  extractErrorMessage,
  isBadRequest,
  isNotFound,
  useGetEventsQuery,
  useGetRunByIdQuery,
} from "@/api/apiSlice";
import { pollingOptions } from "@/api/polling";
import type { PipelineStage } from "@/api/types";
import { NotFound } from "@/components/layout/NotFound";
import { Card, CardAccentBar, CardBody, CardHeader, CardTitle } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { Pagination } from "@/components/ui/Pagination";
import { Spinner } from "@/components/ui/Spinner";
import { EventsTable } from "@/features/events/EventsTable";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";

const PAGE_SIZE = 50;

const SECTIONS: {
  id: "telemetry" | "persistence";
  stage: PipelineStage;
  title: string;
  description: string;
}[] = [
  {
    id: "telemetry",
    stage: "PARSER_TELEMETRY",
    title: "Telemetría del parser",
    description:
      "Un evento por chunk con el conteo de validación de formato y la muestra de errores.",
  },
  {
    id: "persistence",
    stage: "WORKER_PERSISTENCE",
    title: "Persistencia del worker",
    description:
      "Un evento por chunk con insertados, actualizados, sin cambios y errores de base de datos.",
  },
];

function WorkerEventSection({
  correlationId,
  id,
  stage,
  title,
  description,
}: {
  correlationId: string;
  id: string;
  stage: PipelineStage;
  title: string;
  description: string;
}) {
  const [page, setPage] = useState(0);
  const query = useGetEventsQuery(
    { correlationId, stage, page, pageSize: PAGE_SIZE },
    pollingOptions(),
  );

  useGlobalErrorToast({
    refetch: () => void query.refetch(),
    error: query.error,
    isError: query.isError,
  });

  return (
    <Card id={id} className="scroll-mt-24">
      <CardHeader>
        <div className="flex items-center gap-3">
          <CardAccentBar />
          <div>
            <CardTitle>{title}</CardTitle>
            <p className="mt-1 text-xs text-foreground-muted">{description}</p>
          </div>
        </div>
        {query.data && (
          <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
            {query.data.totalCount.toLocaleString()}
          </span>
        )}
      </CardHeader>
      {query.isLoading ? (
        <div className="flex items-center justify-center py-12">
          <Spinner />
        </div>
      ) : query.isError && isBadRequest(query.error) ? (
        <CardBody>
          <ErrorBanner title="Petición inválida" message={extractErrorMessage(query.error)} />
        </CardBody>
      ) : query.data && query.data.items.length === 0 ? (
        <CardBody>
          <EmptyState
            title="Sin eventos en esta etapa"
            description="Todavía no llegó ningún mensaje de este stage para la corrida."
          />
        </CardBody>
      ) : query.data ? (
        <>
          <EventsTable rows={query.data.items} />
          <Pagination
            page={query.data.page}
            pageSize={query.data.pageSize}
            totalCount={query.data.totalCount}
            onPageChange={setPage}
          />
        </>
      ) : null}
    </Card>
  );
}

export function RunWorkerEventsPage() {
  const { correlationId } = useParams<{ correlationId: string }>();
  const runQuery = useGetRunByIdQuery(correlationId ?? "", {
    skip: !correlationId,
    ...pollingOptions(),
  });

  useEffect(() => {
    const anchor = window.location.hash.replace("#", "");
    if (!anchor) return;
    document.getElementById(anchor)?.scrollIntoView({ block: "start" });
  }, [runQuery.data]);

  if (!correlationId) return <NotFound />;
  if (runQuery.isError && isNotFound(runQuery.error)) return <NotFound />;

  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-center gap-2 text-xs text-foreground-muted">
        <Link to="/monitoring" className="text-primary hover:underline">
          ← Pipeline runs
        </Link>
        <span>/</span>
        <Link
          to={`/monitoring/runs/${encodeURIComponent(correlationId)}`}
          className="font-mono text-primary hover:underline"
        >
          {correlationId}
        </Link>
        <span>/</span>
        <span className="text-foreground">Eventos del worker</span>
      </div>

      <Card variant="hero" className="p-7">
        <span className="text-[11px] font-semibold uppercase tracking-widest text-white/90">
          {runQuery.data?.entity ?? "pipeline"} · worker
        </span>
        <h1 className="mt-1 text-3xl font-bold tracking-tight text-foreground-onPrimary">
          Eventos de telemetría y persistencia
        </h1>
        <p className="mt-2 max-w-2xl text-sm text-white/85">
          Cada chunk publica su propio mensaje. Aquí están listados aparte de la
          corrida para no mezclar el resumen con el detalle crudo.
        </p>
      </Card>

      {runQuery.isLoading && (
        <div className="flex items-center justify-center py-6">
          <Spinner />
        </div>
      )}

      {SECTIONS.map((section) => (
        <WorkerEventSection
          key={section.id}
          correlationId={correlationId}
          {...section}
        />
      ))}
    </div>
  );
}
