import { useState } from "react";
import { Link, useParams } from "react-router-dom";
import { useDispatch } from "react-redux";
import type { AppDispatch } from "@/app/store";
import {
  extractErrorMessage,
  isNotFound,
  useGetEventByIdQuery,
  useRepublishDlqEventMutation,
} from "@/api/apiSlice";
import type { PipelineEventResponse } from "@/api/types";
import { buildRunItemRoutePath } from "@/app/routes";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import {
  Card,
  CardAccentBar,
  CardBody,
  CardHeader,
  CardTitle,
} from "@/components/ui/Card";
import { CodeBlock, type CodeBlockLanguage } from "@/components/ui/CodeBlock";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { KeyValueTable } from "@/components/ui/KeyValueTable";
import { Spinner } from "@/components/ui/Spinner";
import { NotFound } from "@/components/layout/NotFound";
import {
  DlqRepublishStatusBadge,
  getDeadLetterDeliveryCount,
  getDeadLetterSourceSubscription,
  isDlqEventRepublished,
} from "@/features/dlq/DlqDashboard";
import { showToast } from "@/features/toast/toastSlice";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";
import { copyToClipboard } from "@/utils/clipboard";
import { downloadBlob } from "@/utils/download";
import {
  fileExtensionForStage,
  mimeTypeForStage,
  prettyPrintForStage,
} from "@/utils/prettyPrint";

export function languageForStage(
  stage: string | null | undefined,
): CodeBlockLanguage {
  switch (stage) {
    case "GCS_UPLOAD":
    case "ORCHESTRATOR_CONTROL":
    case "ORCHESTRATOR":
    case "DLQ":
    case "PARSER_TELEMETRY":
    case "WORKER_PERSISTENCE":
    case "WORKER_MESSAGING_RESPONSE":
      return "json";
    case "WORKER_MESSAGING_REQUEST":
      return "xml";
    default:
      return "text";
  }
}

export function DlqEventDiagnosticsCard({
  event,
  isRepublishing,
  onRepublish,
}: {
  event: PipelineEventResponse;
  isRepublishing?: boolean;
  onRepublish?: () => void;
}) {
  if (event.stage !== "DLQ") return null;

  const deliveryCount = getDeadLetterDeliveryCount(event.attributes);
  const sourceSubscription = getDeadLetterSourceSubscription(event.attributes);
  const sourceProject =
    event.attributes?.CloudPubSubDeadLetterSourceSubscriptionProject ?? "—";
  const sourceTopicPublishTime =
    event.attributes?.CloudPubSubDeadLetterSourceTopicPublishTime ?? "—";
  const republished = isDlqEventRepublished(event);

  return (
    <Card
      className="border-status-danger/40"
      data-testid="dlq-event-diagnostics-card"
    >
      <CardHeader>
        <div className="flex items-center gap-3">
          <CardAccentBar />
          <CardTitle>Diagnóstico Dead-Letter Queue (DLQ)</CardTitle>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <Badge kind="danger">
            {deliveryCount === "—" ? "DLQ" : `${deliveryCount} intentos fallidos`}
          </Badge>
          <DlqRepublishStatusBadge event={event} />
        </div>
      </CardHeader>
      <CardBody className="flex flex-col gap-4">
        <dl className="grid grid-cols-1 gap-x-6 gap-y-3 text-xs sm:grid-cols-2">
          <div>
            <dt className="text-[11px] font-semibold uppercase tracking-wide text-foreground-subtle">
              Intentos de entrega (CloudPubSubDeadLetterSourceDeliveryCount)
            </dt>
            <dd className="mt-0.5 font-mono text-sm font-semibold text-status-danger">
              {deliveryCount}
            </dd>
          </div>
          <div>
            <dt className="text-[11px] font-semibold uppercase tracking-wide text-foreground-subtle">
              Suscripción origen (CloudPubSubDeadLetterSourceSubscription)
            </dt>
            <dd className="mt-0.5 break-all font-mono text-foreground">
              {sourceSubscription}
            </dd>
          </div>
          <div>
            <dt className="text-[11px] font-semibold uppercase tracking-wide text-foreground-subtle">
              Proyecto GCP (CloudPubSubDeadLetterSourceSubscriptionProject)
            </dt>
            <dd className="mt-0.5 font-mono text-foreground">{sourceProject}</dd>
          </div>
          <div>
            <dt className="text-[11px] font-semibold uppercase tracking-wide text-foreground-subtle">
              Publicación en tópico origen (CloudPubSubDeadLetterSourceTopicPublishTime)
            </dt>
            <dd className="mt-0.5 font-mono text-foreground">
              {sourceTopicPublishTime}
            </dd>
          </div>
          <div>
            <dt className="text-[11px] font-semibold uppercase tracking-wide text-foreground-subtle">
              Último reenvío al tópico principal
            </dt>
            <dd className="mt-0.5 font-mono text-foreground">
              {event.republishedAt ? formatUtc(event.republishedAt) : "No reenviado"}
            </dd>
          </div>
          <div>
            <dt className="text-[11px] font-semibold uppercase tracking-wide text-foreground-subtle">
              Nuevo messageId publicado (republishedMessageId)
            </dt>
            <dd className="mt-0.5 break-all font-mono text-foreground">
              {event.republishedMessageId ?? "—"}
            </dd>
          </div>
        </dl>

        <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border-contrast-soft pt-3">
          <span className="text-xs text-foreground-muted">
            Al reenviar, se eliminan los atributos{" "}
            <code className="font-mono">CloudPubSubDeadLetter*</code> y se
            publica el payload original en el tópico principal.
          </span>
          <div className="flex flex-wrap items-center gap-2">
            <Link
              to="/monitoring/dlq"
              className="rounded-lg border border-border-default bg-background-raised px-3 py-1.5 text-xs font-medium text-foreground-muted transition-colors hover:border-primary/40 hover:text-primary"
            >
              Ver bandeja DLQ
            </Link>
            <button
              type="button"
              disabled={isRepublishing}
              onClick={onRepublish}
              data-testid="event-detail-republish-btn"
              className="inline-flex items-center gap-1.5 rounded-lg bg-primary px-3.5 py-2 text-xs font-semibold text-foreground-onPrimary shadow-sm transition-colors hover:bg-primary-hover disabled:cursor-not-allowed disabled:opacity-50"
            >
              {isRepublishing
                ? "Reenviando…"
                : republished
                  ? "Volver a reenviar al tópico principal"
                  : "Reenviar al tópico principal"}
            </button>
          </div>
        </div>
      </CardBody>
    </Card>
  );
}

export function EventDetail() {
  const params = useParams<{ eventId: string }>();
  const dispatch = useDispatch<AppDispatch>();
  const eventId = params.eventId ?? "";

  const query = useGetEventByIdQuery(eventId, { skip: !eventId });
  const [republishDlqEvent, republishState] = useRepublishDlqEventMutation();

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
      setTimeout(() => setCopied(false), 2000);
    } catch (e) {
      setCopyError(e instanceof Error ? e.message : "No se pudo copiar");
    }
  };

  const handleDownload = () => {
    try {
      downloadBlob(pretty, fileName, mime);
    } catch (e) {
      // eslint-disable-next-line no-console
      console.warn("[EventDetail] download falló:", e);
    }
  };

  const handleRepublish = async () => {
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
    }
  };

  return (
    <div className="flex flex-col gap-6">
      <div>
        <div className="flex items-center gap-3 text-xs font-semibold text-foreground-muted">
          <Link to="/monitoring" className="transition-colors hover:text-primary">
            ← Runs
          </Link>
          {event.stage === "DLQ" && (
            <>
              <span className="text-foreground-subtle">·</span>
              <Link
                to="/monitoring/dlq"
                className="text-status-danger transition-colors hover:underline"
              >
                Bandeja DLQ
              </Link>
            </>
          )}
          {event.correlationId && (
            <>
              <span className="text-foreground-subtle">·</span>
              <Link
                to={`/monitoring/runs/${encodeURIComponent(event.correlationId)}`}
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
                    : `/monitoring/items/${encodeURIComponent(event.fileName)}`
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
              <span>
                listener:{" "}
                <span className="font-semibold text-foreground-onPrimary">
                  {event.listener}
                </span>
              </span>
              <span>·</span>
              <span className="font-mono break-all">
                messageId: {event.messageId}
              </span>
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

      <DlqEventDiagnosticsCard
        event={event}
        isRepublishing={republishState.isLoading}
        onRepublish={() => void handleRepublish()}
      />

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
              ...(event.stage === "DLQ"
                ? {
                    republishCount:
                      event.republishCount !== undefined &&
                      event.republishCount !== null
                        ? String(event.republishCount)
                        : "0",
                    republishedAt: event.republishedAt
                      ? formatUtc(event.republishedAt)
                      : null,
                    republishedMessageId: event.republishedMessageId ?? null,
                  }
                : {}),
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
