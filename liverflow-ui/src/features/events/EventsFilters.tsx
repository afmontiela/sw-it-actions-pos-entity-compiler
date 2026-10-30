import { useState, type FormEvent } from "react";
import type { GetEventsParams, PipelineStage } from "@/api/types";
import { LISTENER_NAMES, PIPELINE_STAGES } from "@/api/types";
import { Button } from "@/components/ui/Button";

type Draft = Pick<
  GetEventsParams,
  "correlationId" | "listener" | "stage" | "from" | "to"
>;

interface EventsFiltersProps {
  value: Draft;
  onChange: (next: Draft) => void;
  onReset: () => void;
}

function isoFromDatetimeLocal(v: string): string | undefined {
  return v ? `${v}:00Z` : undefined;
}

function isoToDatetimeLocal(iso: string | undefined): string {
  if (!iso) return "";
  const m = /^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2})/.exec(iso);
  return m ? m[1]! : "";
}

export function EventsFilters({
  value,
  onChange,
  onReset,
}: EventsFiltersProps) {
  const [draft, setDraft] = useState<Draft>({
    correlationId: value.correlationId ?? "",
    listener: value.listener ?? "",
    stage: value.stage,
    from: value.from,
    to: value.to,
  });

  const handleSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    onChange({
      correlationId: draft.correlationId?.trim() || undefined,
      listener: draft.listener?.trim() || undefined,
      stage: draft.stage || undefined,
      from: draft.from || undefined,
      to: draft.to || undefined,
    });
  };

  const handleReset = () => {
    const empty: Draft = {
      correlationId: "",
      listener: "",
      stage: undefined,
      from: undefined,
      to: undefined,
    };
    setDraft(empty);
    onReset();
  };

  const inputClass =
    "h-10 w-full rounded-xl border border-border-contrast bg-background-raised px-3.5 text-sm text-foreground " +
    "placeholder:text-foreground-subtle " +
    "focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/25";

  return (
    <form
      onSubmit={handleSubmit}
      className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3"
      aria-label="Filtros de eventos"
    >
      <label className="flex flex-col gap-1 text-xs font-medium text-foreground-muted sm:col-span-2 lg:col-span-1">
        correlationId
        <input
          type="text"
          placeholder="UUID del run"
          value={draft.correlationId ?? ""}
          onChange={(e) =>
            setDraft((d) => ({ ...d, correlationId: e.target.value }))
          }
          className={inputClass}
        />
      </label>

      <label className="flex flex-col gap-1 text-xs font-medium text-foreground-muted">
        listener
        <select
          value={draft.listener ?? ""}
          onChange={(e) =>
            setDraft((d) => ({ ...d, listener: e.target.value || undefined }))
          }
          className={inputClass}
        >
          <option value="">Cualquiera</option>
          {LISTENER_NAMES.map((l) => (
            <option key={l} value={l}>
              {l}
            </option>
          ))}
        </select>
      </label>

      <label className="flex flex-col gap-1 text-xs font-medium text-foreground-muted">
        stage
        <select
          value={draft.stage ?? ""}
          onChange={(e) =>
            setDraft((d) => ({
              ...d,
              stage: (e.target.value || undefined) as PipelineStage | undefined,
            }))
          }
          className={inputClass}
        >
          <option value="">Cualquiera</option>
          {PIPELINE_STAGES.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
      </label>

      <label className="flex flex-col gap-1 text-xs font-medium text-foreground-muted">
        Desde (UTC)
        <input
          type="datetime-local"
          value={isoToDatetimeLocal(draft.from)}
          onChange={(e) =>
            setDraft((d) => ({
              ...d,
              from: isoFromDatetimeLocal(e.target.value),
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
              to: isoFromDatetimeLocal(e.target.value),
            }))
          }
          className={inputClass}
        />
      </label>

      <div className="flex items-end gap-2">
        <Button type="submit" variant="primary" size="md" className="flex-1">
          Explorar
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
