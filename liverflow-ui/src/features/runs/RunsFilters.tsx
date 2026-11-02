import { useState, type FormEvent } from "react";
import type { GetRunsParams, RunStatus } from "@/api/types";
import { RUN_STATUSES } from "@/api/types";
import { Button } from "@/components/ui/Button";

type FilterValues = Pick<GetRunsParams, "status" | "entity" | "from" | "to">;

interface RunsFiltersProps {
  value: FilterValues;
  onChange: (next: FilterValues) => void;
}

/** Convierte "2026-10-13T12:30" (datetime-local) → "2026-10-13T12:30:00Z" */
function datetimeLocalToIso(v: string): string | undefined {
  if (!v) return undefined;
  // input value es siempre `YYYY-MM-DDTHH:mm` sin segundos ni zone
  return `${v}:00Z`;
}

/** Inverso: "2026-10-13T12:30:00Z" → "2026-10-13T12:30" (truncando) */
function isoToDatetimeLocal(iso: string | undefined): string {
  if (!iso) return "";
  const match = /^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2})/.exec(iso);
  return match ? match[1]! : "";
}

export function RunsFilters({ value, onChange }: RunsFiltersProps) {
  const [draft, setDraft] = useState<FilterValues>({
    status: value.status,
    entity: value.entity ?? "",
    from: value.from,
    to: value.to,
  });

  const handleSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    onChange({
      status: draft.status || undefined,
      entity: draft.entity?.trim() ? draft.entity.trim() : undefined,
      from: draft.from || undefined,
      to: draft.to || undefined,
    });
  };

  const handleReset = () => {
    const empty: FilterValues = {
      status: undefined,
      entity: "",
      from: undefined,
      to: undefined,
    };
    setDraft(empty);
    onChange({
      status: undefined,
      entity: undefined,
      from: undefined,
      to: undefined,
    });
  };

  const inputClass =
    "h-10 w-full rounded-xl border border-border-contrast bg-background-raised px-3.5 text-sm text-foreground " +
    "placeholder:text-foreground-subtle " +
    "focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/25";

  return (
    <form
      onSubmit={handleSubmit}
      className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-5"
      aria-label="Filtros de runs"
    >
      <label className="flex flex-col gap-1 text-xs font-medium text-foreground-muted">
        Status
        <select
          value={draft.status ?? ""}
          onChange={(e) =>
            setDraft((d) => ({
              ...d,
              status: (e.target.value || undefined) as RunStatus | undefined,
            }))
          }
          className={inputClass}
        >
          <option value="">Cualquiera</option>
          {RUN_STATUSES.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
      </label>

      <label className="flex flex-col gap-1 text-xs font-medium text-foreground-muted">
        Entity
        <input
          type="text"
          placeholder="p.ej. exrates"
          value={draft.entity ?? ""}
          onChange={(e) =>
            setDraft((d) => ({ ...d, entity: e.target.value }))
          }
          className={inputClass}
        />
      </label>

      <label className="flex flex-col gap-1 text-xs font-medium text-foreground-muted">
        Desde (UTC)
        <input
          type="datetime-local"
          value={isoToDatetimeLocal(draft.from)}
          onChange={(e) =>
            setDraft((d) => ({
              ...d,
              from: datetimeLocalToIso(e.target.value),
            }))
          }
          className={inputClass}
        />
      </label>

      <label className="flex flex-col gap-1 text-xs font-medium text-foreground-muted">
        Hasta (UTC)
        <input
          type="datetime-local"
          value={isoToDatetimeLocal(draft.to)}
          onChange={(e) =>
            setDraft((d) => ({
              ...d,
              to: datetimeLocalToIso(e.target.value),
            }))
          }
          className={inputClass}
        />
      </label>

      <div className="flex items-end gap-2">
        <Button type="submit" variant="primary" size="md" className="flex-1">
          Aplicar
        </Button>
        <Button
          type="button"
          variant="ghost"
          size="md"
          onClick={handleReset}
        >
          Limpiar
        </Button>
      </div>
    </form>
  );
}
