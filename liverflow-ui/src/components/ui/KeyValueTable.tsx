import { EmptyState } from "./EmptyState";

interface KeyValueTableProps {
  data: Record<string, unknown> | null | undefined;
  emptyMessage?: string;
}

function formatValue(v: unknown): string {
  if (v === null || v === undefined) return "—";
  if (typeof v === "string") return v;
  if (typeof v === "number" || typeof v === "boolean") return String(v);
  try {
    return JSON.stringify(v);
  } catch {
    return String(v);
  }
}

export function KeyValueTable({ data, emptyMessage }: KeyValueTableProps) {
  const entries = data ? Object.entries(data) : [];
  if (entries.length === 0) {
    return (
      <EmptyState
        title="Sin campos"
        description={emptyMessage ?? "No hay datos parseados para mostrar."}
      />
    );
  }
  return (
    <dl className="divide-y divide-border-contrast-soft text-sm">
      {entries.map(([k, v]) => (
        <div
          key={k}
          className="grid grid-cols-[160px_1fr] items-start gap-4 px-4 py-2"
        >
          <dt className="text-xs font-medium text-foreground-muted">{k}</dt>
          <dd className="font-mono text-xs text-foreground break-all">
            {formatValue(v)}
          </dd>
        </div>
      ))}
    </dl>
  );
}
