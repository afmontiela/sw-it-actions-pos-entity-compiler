import { useState } from "react";
import { Link, useParams } from "react-router-dom";
import {
  extractErrorMessage,
  isNotFound,
  useGetEventByIdQuery,
} from "@/api/apiSlice";
import { buildRunItemRoutePath } from "@/app/routes";
import { Button } from "@/components/ui/Button";
import { Card, CardAccentBar, CardBody, CardHeader, CardTitle } from "@/components/ui/Card";
import { CodeBlock, type CodeBlockLanguage } from "@/components/ui/CodeBlock";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { KeyValueTable } from "@/components/ui/KeyValueTable";
import { Spinner } from "@/components/ui/Spinner";
import { NotFound } from "@/components/layout/NotFound";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";
import { copyToClipboard } from "@/utils/clipboard";
import { downloadBlob } from "@/utils/download";
import {
  fileExtensionForStage,
  mimeTypeForStage,
  prettyPrintForStage,
} from "@/utils/prettyPrint";

function languageForStage(stage: string | null | undefined): CodeBlockLanguage {
  switch (stage) {
    case "GCS_UPLOAD":
    case "ORCHESTRATOR":
    case "WORKER_MESSAGING_RESPONSE":
      return "json";
    case "WORKER_MESSAGING_REQUEST":
      return "xml";
    default:
      return "text";
  }
}

export function EventDetail() {
  const params = useParams<{ eventId: string }>();
  const eventId = params.eventId ?? "";

  const query = useGetEventByIdQuery(eventId, { skip: !eventId });

  useGlobalErrorToast({
    refetch: () => void query.refetch(),
    error: query.error,
    isError: query.isError,
  });

  const [copied, setCopied] = useState(false);
  const [copyError, setCopyError] = useState<string | null>(null);

  if (!eventId) {
    return (
      <NotFound
        title="eventId ausente"
        message="La URL no contiene un eventId válido."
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
        title="Evento no encontrado"
        message={extractErrorMessage(query.error)}
      />
    );
  }

  if (!query.data) {
    return (
      <ErrorBanner
        title="No se pudo cargar el evento"
        message={extractErrorMessage(query.error)}
      />
    );
  }

  const event = query.data;
  const pretty = prettyPrintForStage(event.payloadRaw, event.stage);
  const lang = languageForStage(event.stage);
  const fileName = `event-${event.messageId}.${fileExtensionForStage(event.stage)}`;
  const mime = mimeTypeForStage(event.stage);

  const handleCopy = async () => {
    setCopyError(null);
    try {
      await copyToClipboard(pretty);
      setCopied(true);
      // Reset del badge "Copiado" después de 2s
      setTimeout(() => setCopied(false), 2000);
    } catch (e) {
      setCopyError(e instanceof Error ? e.message : "No se pudo copiar");
    }
  };

  const handleDownload = () => {
    try {
      downloadBlob(pretty, fileName, mime);
    } catch (e) {
      // Fallback: si el browser bloquea el download, intenta copiar al menos.
      // eslint-disable-next-line no-console
      console.warn("[EventDetail] download falló:", e);
    }
  };

  return (
    <div className="flex flex-col gap-6">
      <div>
        <div className="flex items-center gap-3 text-xs font-semibold text-foreground-muted">
          <Link to="/" className="transition-colors hover:text-primary">
            ← Runs
          </Link>
          {event.correlationId && (
            <>
              <span className="text-foreground-subtle">·</span>
              <Link
                to={`/runs/${encodeURIComponent(event.correlationId)}`}
                className="font-mono transition-colors hover:text-primary"
              >
                {event.correlationId}
              </Link>
            </>
          )}
          {event.fileName && (
            <>
              <span className="text-foreground-subtle">·</span>
              <Link
                to={
                  event.correlationId
                    ? buildRunItemRoutePath(event.correlationId, event.fileName)
                    : `/items/${encodeURIComponent(event.fileName)}`
                }
                className="font-mono transition-colors hover:text-primary"
              >
                {event.fileName}
              </Link>
            </>
          )}
        </div>
      </div>

      <Card variant="hero" className="p-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="min-w-0">
            <span className="text-[11px] font-semibold uppercase tracking-widest text-white/90">
              evento pub/sub
            </span>
            <h1 className="mt-1 text-2xl font-bold tracking-tight text-foreground-onPrimary break-all">
              {event.stage}
            </h1>
            <div className="mt-3 flex flex-wrap items-center gap-3 text-sm text-white/85">
              <span>listener: <span className="font-semibold text-foreground-onPrimary">{event.listener}</span></span>
              <span>·</span>
              <span className="font-mono break-all">messageId: {event.messageId}</span>
              {event.publishTime && (
                <>
                  <span>·</span>
                  <span>publicado {formatRelative(event.publishTime)}</span>
                </>
              )}
            </div>
          </div>
        </div>
      </Card>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Metadata</CardTitle>
          </div>
        </CardHeader>
        <CardBody className="px-0 py-0">
          <KeyValueTable
            data={{
              publishTime: formatUtc(event.publishTime),
              receivedAt: event.receivedAt ? formatUtc(event.receivedAt) : null,
              correlationId: event.correlationId,
              fileName: event.fileName,
              moduleName: event.moduleName,
            }}
            emptyMessage="Este evento no trae metadata."
          />
        </CardBody>
      </Card>

      {event.attributes && Object.keys(event.attributes).length > 0 && (
        <Card>
          <CardHeader>
            <div className="flex items-center gap-3">
              <CardAccentBar />
              <CardTitle>Attributes de Pub/Sub</CardTitle>
            </div>
            <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
              {Object.keys(event.attributes).length} total
            </span>
          </CardHeader>
          <CardBody className="px-0 py-0">
            <KeyValueTable data={event.attributes} />
          </CardBody>
        </Card>
      )}

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Payload crudo</CardTitle>
          </div>
          <div className="flex items-center gap-2">
            <Button
              variant="ghost"
              size="sm"
              onClick={handleCopy}
              disabled={!event.payloadRaw}
            >
              {copied ? "Copiado ✓" : "Copiar"}
            </Button>
            <Button
              variant="secondary"
              size="sm"
              onClick={handleDownload}
              disabled={!event.payloadRaw}
            >
              Descargar {fileExtensionForStage(event.stage).toUpperCase()}
            </Button>
          </div>
        </CardHeader>
        <CardBody>
          {copyError && (
            <ErrorBanner title="Clipboard" message={copyError} className="mb-3" />
          )}
          {event.payloadRaw ? (
            <CodeBlock content={pretty} language={lang} />
          ) : (
            <EmptyState
              title="Sin payload"
              description={
                event.stage === "WORKER_MESSAGING_REQUEST"
                  ? "El XML de los eventos WORKER_MESSAGING_REQUEST no se duplica en pipelineEvents. Puedes inspeccionarlo desde el detalle del ítem."
                  : "Este evento llegó sin cuerpo (muy raro — probablemente un ACK vacío)."
              }
            />
          )}
        </CardBody>
      </Card>
    </div>
  );
}
