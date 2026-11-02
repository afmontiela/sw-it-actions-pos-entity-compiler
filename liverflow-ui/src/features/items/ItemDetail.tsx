import { Link, useParams } from "react-router-dom";
import {
  extractErrorMessage,
  isNotFound,
  useGetItemByFileNameQuery,
} from "@/api/apiSlice";
import { Button } from "@/components/ui/Button";
import { Card, CardAccentBar, CardBody, CardHeader, CardTitle } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { ItemStatusBadge } from "@/components/ui/Badge";
import { KeyValueTable } from "@/components/ui/KeyValueTable";
import { Spinner } from "@/components/ui/Spinner";
import { NotFound } from "@/components/layout/NotFound";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";

export function ItemDetail() {
  const params = useParams<{ fileName: string }>();
  // React Router v6 permite dots dentro de `:param`, así que la extensión
  // `.xml` llega intacta en `params.fileName`.
  const fileName = params.fileName ?? "";

  const query = useGetItemByFileNameQuery(fileName, { skip: !fileName });

  useGlobalErrorToast({
    refetch: () => void query.refetch(),
    error: query.error,
    isError: query.isError,
  });

  if (!fileName) {
    return (
      <NotFound
        title="fileName ausente"
        message="La URL no contiene un fileName válido."
      />
    );
  }

  if (query.isLoading) {
    return (
      <div className="flex items-center justify-center py-16">
        <Spinner />
      </div>
    );
  }

  if (query.isError && isNotFound(query.error)) {
    return (
      <NotFound
        title="Item no encontrado"
        message={extractErrorMessage(query.error)}
      />
    );
  }

  if (!query.data) {
    return (
      <ErrorBanner
        title="No se pudo cargar el item"
        message={extractErrorMessage(query.error)}
      />
    );
  }

  const item = query.data;

  return (
    <div className="flex flex-col gap-6">
      <div>
        <div className="flex items-center gap-3 text-xs font-semibold text-foreground-muted">
          <Link to="/" className="transition-colors hover:text-primary">
            ← Runs
          </Link>
          {item.correlationId && (
            <>
              <span className="text-foreground-subtle">·</span>
              <Link
                to={`/runs/${encodeURIComponent(item.correlationId)}`}
                className="font-mono transition-colors hover:text-primary"
              >
                {item.correlationId}
              </Link>
            </>
          )}
        </div>
      </div>

      <Card variant="hero" className="p-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="min-w-0">
            <span className="text-[11px] font-semibold uppercase tracking-widest text-white/90">
              item xml
            </span>
            <h1 className="mt-1 text-2xl font-bold tracking-tight text-foreground-onPrimary break-all">
              {item.fileName}
            </h1>
            <div className="mt-3 flex flex-wrap items-center gap-3 text-sm text-white/85">
              <ItemStatusBadge status={item.status} />
              {item.entity && <span>entity: {item.entity}</span>}
              {item.updatedAt && (
                <span>
                  actualizado{" "}
                  <span className="font-semibold text-foreground-onPrimary">
                    {formatRelative(item.updatedAt)}
                  </span>
                </span>
              )}
            </div>
          </div>
          {item.correlationId && (
            <Link to={`/runs/${encodeURIComponent(item.correlationId)}`}>
              <Button variant="secondary" size="md" className="!bg-background-raised !text-primary hover:!bg-background-raised/90">
                Ver run padre
              </Button>
            </Link>
          )}
        </div>
      </Card>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>XML parseado</CardTitle>
          </div>
          <div className="flex items-center gap-2">
            {item.parsed?.publishedAt && (
              <span className="rounded-full bg-primary-soft px-3 py-1 text-[11px] font-semibold uppercase tracking-wide text-primary">
                publishedAt {formatUtc(item.parsed.publishedAt)}
              </span>
            )}
            {/*
              Deep-link al evento crudo que trajo este XML. Sólo visible si
              `parsed` existe (si `null`, el item está en PARSED_PENDING y no
              hay nada que linkear todavía). Si `parsed` existe pero su
              `eventId` es null (legacy), el botón sale deshabilitado.
            */}
            {item.parsed &&
              (item.parsed.eventId ? (
                <Link to={`/events/${item.parsed.eventId}`}>
                  <Button variant="ghost" size="sm">
                    Ver XML crudo ↗
                  </Button>
                </Link>
              ) : (
                <Button
                  variant="ghost"
                  size="sm"
                  disabled
                  title="XML parseado sin pointer al evento (item legacy)"
                >
                  Ver XML crudo ↗
                </Button>
              ))}
          </div>
        </CardHeader>
        <CardBody className="px-0 py-0">
          <KeyValueTable
            data={item.parsed?.data ?? null}
            emptyMessage="El worker-parser todavía no ha publicado este XML."
          />
        </CardBody>
      </Card>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Responses</CardTitle>
          </div>
          <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
            {item.responseCount.toLocaleString()} total
          </span>
        </CardHeader>
        <CardBody>
          {item.responses.length === 0 ? (
            <EmptyState
              title="Sin respuestas aún"
              description="El worker-messaging todavía no ha recibido ACK para este XML."
            />
          ) : (
            <ul className="divide-y divide-border-contrast-soft">
              {item.responses.map((r) => (
                <li
                  key={r.messageId}
                  className="flex flex-wrap items-center justify-between gap-3 py-3"
                >
                  <div className="flex flex-col text-xs">
                    <span className="font-mono text-foreground">
                      {r.messageId}
                    </span>
                    <span className="text-foreground-subtle">
                      publishedAt {formatUtc(r.publishedAt)} ·{" "}
                      {formatRelative(r.publishedAt)}
                    </span>
                  </div>
                  <div className="flex items-center gap-3">
                    <span className="font-mono text-xs text-foreground-muted">
                      acceptedCount:{" "}
                      <span className="font-semibold text-foreground">
                        {r.acceptedCount ?? "—"}
                      </span>
                    </span>
                    {/*
                      Deep-link a la response cruda. Mismo patrón que arriba:
                      si `eventId` existe → link habilitado, si es null (legacy
                      response) → botón ghost deshabilitado con tooltip.
                    */}
                    {r.eventId ? (
                      <Link to={`/events/${r.eventId}`}>
                        <Button variant="ghost" size="sm">
                          Ver response cruda ↗
                        </Button>
                      </Link>
                    ) : (
                      <Button
                        variant="ghost"
                        size="sm"
                        disabled
                        title="Response sin pointer al evento (entrada legacy)"
                      >
                        Ver response cruda ↗
                      </Button>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
        </CardBody>
      </Card>
    </div>
  );
}
