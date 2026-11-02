import { clsx } from "clsx";
import type { PropsWithChildren } from "react";
import type { ItemStatus, RunStatus } from "@/api/types";

type RunKind =
  | "neutral"
  | "info"
  | "success"
  | "warning"
  | "danger"
  | "primary";

// Pills estilo "friendly dashboard": fondo soft pastel + texto saturado +
// borde del mismo color pero más tenue. Legibles sobre fondo claro sin
// gritar.
// Pills con FILL sólido (no outlined apenas-visible). Cada status tiene
// un color distintivo que se lee de un vistazo contra el fondo claro.
const kindClasses: Record<RunKind, string> = {
  neutral:
    "bg-background-sunken text-foreground-muted",
  info:
    "bg-status-info/20 text-status-info",
  success:
    "bg-status-success/25 text-status-success",
  warning:
    "bg-status-warning/25 text-status-warning",
  danger:
    "bg-status-danger/20 text-status-danger",
  primary:
    "bg-primary/15 text-primary",
};

export function Badge({
  kind = "neutral",
  className,
  children,
}: PropsWithChildren<{ kind?: RunKind; className?: string }>) {
  return (
    <span
      className={clsx(
        "inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-[11px] font-semibold tracking-wide whitespace-nowrap",
        kindClasses[kind],
        className,
      )}
    >
      {children}
    </span>
  );
}

/**
 * Formatea un status enum (`UPPER_SNAKE_CASE`) a label human-friendly
 * (`upper snake`). Defensivo contra `null`/`undefined`/strings vacíos — devuelve
 * "desconocido" para que el badge nunca crashee aunque el backend mande un doc
 * legacy sin `status` seteado (p.ej. runs previos a que ese campo fuera
 * obligatorio en el modelo Mongo). Exportado para unit tests.
 */
export function formatStatusLabel(status: string | null | undefined): string {
  if (!status) return "desconocido";
  return status.toLowerCase().replace(/_/g, " ");
}

/**
 * Mapea `RunStatus` → kind + label legible. Acepta `null`/`undefined` para
 * tolerar runs legacy donde el backend no setea `status` (bug conocido con
 * datos antiguos de Mongo); en ese caso el badge se renderiza en modo neutral
 * con label "desconocido" en vez de crashear la vista entera.
 */
export function RunStatusBadge({
  status,
}: {
  status: RunStatus | null | undefined;
}) {
  const kind: RunKind =
    status === "COMPLETED"
      ? "success"
      : status === "IN_PROGRESS" || status === "DISPATCHED"
        ? "primary"
        : status === "UPLOADED"
          ? "info"
          : status === "PARTIAL"
            ? "warning"
            : status === "STALLED"
              ? "danger"
              : "neutral";

  return <Badge kind={kind}>{formatStatusLabel(status)}</Badge>;
}

/** Equivalente a `RunStatusBadge` para items; mismas garantías defensivas. */
export function ItemStatusBadge({
  status,
}: {
  status: ItemStatus | null | undefined;
}) {
  const kind: RunKind =
    status === "ACCEPTED"
      ? "success"
      : status === "PARSED"
        ? "primary"
        : status === "PARSED_PENDING"
          ? "warning"
          : status === "REJECTED"
            ? "danger"
            : "neutral";

  return <Badge kind={kind}>{formatStatusLabel(status)}</Badge>;
}
