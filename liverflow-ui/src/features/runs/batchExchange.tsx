import type { PipelineItemResponse } from "@/api/types";
import { Badge } from "@/components/ui/Badge";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";

export type RequestMark = "Enviado" | "Pendiente" | "Aún no sale";
export type ResponseMark = "Aceptado" | "Rechazado" | "Esperando" | "Sin respuesta";

export interface BatchExchange {
  requestLabel: RequestMark;
  requestAt: string | null;
  responseLabel: ResponseMark;
  responseAt: string | null;
  acceptedCount: number | null;
}

function latestResponseAt(item: PipelineItemResponse): string | null {
  const stamps = item.responses
    .map((response) => response.publishedAt)
    .filter((stamp): stamp is string => Boolean(stamp))
    .sort();
  return stamps.length > 0 ? stamps[stamps.length - 1]! : null;
}

/**
 * Traduce el item de un lote a "¿ya se mandó?" y "¿ya lo aceptaron?",
 * con la hora de cada paso cuando existe.
 */
export function describeBatchExchange(item: PipelineItemResponse): BatchExchange {
  const parsed = item.parsed;
  const requestSent =
    parsed != null && (parsed.messageId != null || parsed.publishedAt != null);
  const requestLabel: RequestMark = requestSent
    ? "Enviado"
    : item.status === "PARSED_PENDING"
      ? "Aún no sale"
      : "Pendiente";

  const acceptedCount = item.responses.reduce(
    (sum, response) => sum + (response.acceptedCount ?? 0),
    0,
  );
  const anyAccepted =
    item.status === "ACCEPTED" ||
    item.responses.some((response) => (response.acceptedCount ?? 0) > 0);

  let responseLabel: ResponseMark;
  if (item.responses.length === 0 && item.status !== "ACCEPTED") {
    responseLabel = requestSent ? "Esperando" : "Sin respuesta";
  } else if (anyAccepted) {
    responseLabel = "Aceptado";
  } else {
    responseLabel = "Rechazado";
  }

  return {
    requestLabel,
    requestAt: requestSent ? (parsed?.publishedAt ?? null) : null,
    responseLabel,
    responseAt: item.responses.length > 0 ? latestResponseAt(item) : null,
    acceptedCount: item.responses.length > 0 ? acceptedCount : null,
  };
}

function markKind(label: RequestMark | ResponseMark) {
  if (label === "Enviado" || label === "Aceptado") return "success" as const;
  if (label === "Rechazado") return "danger" as const;
  if (label === "Esperando" || label === "Aún no sale") return "warning" as const;
  return "neutral" as const;
}

export function BatchExchangeMark({
  label,
  at,
  detail,
}: {
  label: RequestMark | ResponseMark;
  at: string | null;
  detail?: string | null;
}) {
  return (
    <div className="flex flex-col items-start gap-1">
      <Badge kind={markKind(label)}>{label}</Badge>
      {at && (
        <span className="text-[11px] leading-tight text-foreground-subtle">
          {formatRelative(at)} · {formatUtc(at)}
        </span>
      )}
      {detail && (
        <span className="text-[11px] leading-tight text-foreground-muted">{detail}</span>
      )}
    </div>
  );
}
