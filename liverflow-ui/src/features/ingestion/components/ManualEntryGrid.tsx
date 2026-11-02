import { clsx } from "clsx";
import { useCallback } from "react";
import { Button } from "@/components/ui/Button";
import {
  createEmptyRow,
  isRowNonEmpty,
  type EntityMetadata,
  type ManualEntryRow,
} from "@/features/ingestion/entityMetadata";

export interface ManualEntryGridProps {
  metadata: EntityMetadata;
  rows: ManualEntryRow[];
  onRowsChange: (rows: ManualEntryRow[]) => void;
  /** Deshabilita todos los inputs y los botones (durante submit). */
  disabled?: boolean;
  /**
   * Errores pre-computados por {@link validateManualRows}. Si no es undefined
   * y tiene entries, se renderizan como lista debajo de la tabla. El Grid
   * NO corre validación por sí mismo — eso vive en el parent para que el
   * botón "Ingestar" los pueda consumir también.
   */
  validationErrors?: string[];
  className?: string;
}

/**
 * Grilla editable para el modo "Escribir manualmente" de la ingesta.
 * Cada fila = un registro para el backend. Las columnas y su orden vienen
 * de `metadata.columns`; el serializer en {@link serializeManualRows}
 * reconstruye el payload posicionalmente.
 *
 * Patrón "controlled component": todo el estado vive en el padre
 * ({@link EntityIngestionPage}) para que el payload final (serialización +
 * validación) se construya en un solo lugar al submit.
 *
 * Accesibilidad:
 *   - `<table>` semántica con `<thead>` y `<tbody>`.
 *   - `<th scope="col">` con `aria-sort="none"` para lectores de pantalla.
 *   - Cada input tiene `aria-label` que combina columna + número de fila
 *     ("Fila 2 · Store").
 *   - Botón "Eliminar fila" tiene `aria-label` descriptivo.
 *
 * Si {@code metadata.columns} está vacío (entidad desconocida), el Grid
 * renderiza un mensaje aclaratorio en vez de la tabla.
 */
export function ManualEntryGrid({
  metadata,
  rows,
  onRowsChange,
  disabled = false,
  validationErrors,
  className,
}: ManualEntryGridProps) {
  const addRow = useCallback(() => {
    if (disabled) return;
    onRowsChange([...rows, createEmptyRow(metadata)]);
  }, [rows, onRowsChange, metadata, disabled]);

  const removeRow = useCallback(
    (index: number) => {
      if (disabled) return;
      // Garantizamos siempre al menos 1 fila para que el user tenga dónde escribir.
      const next = rows.filter((_, i) => i !== index);
      onRowsChange(next.length > 0 ? next : [createEmptyRow(metadata)]);
    },
    [rows, onRowsChange, metadata, disabled],
  );

  const updateCell = useCallback(
    (rowIndex: number, columnKey: string, value: string) => {
      if (disabled) return;
      const next = rows.map((row, i) =>
        i === rowIndex ? { ...row, [columnKey]: value } : row,
      );
      onRowsChange(next);
    },
    [rows, onRowsChange, disabled],
  );

  // Entidad desconocida (fallback metadata): no podemos renderizar schema.
  if (metadata.columns.length === 0) {
    return (
      <div
        className={clsx(
          "rounded-2xl border border-dashed border-border-contrast",
          "bg-background-sunken/60 p-6 text-center text-sm text-foreground-muted",
          className,
        )}
      >
        El esquema de columnas de <strong>{metadata.humanName}</strong> no está
        definido en el UI. Usa el modo <strong>“Subir archivo”</strong> y provee
        el archivo que el compilador espera.
      </div>
    );
  }

  const nonEmptyCount = rows.filter((r) => isRowNonEmpty(r, metadata)).length;

  return (
    <div className={className}>
      {/* Meta-info: cuántas filas con datos / total. Ayuda a saber qué se emitirá. */}
      <div className="mb-3 flex items-center justify-between text-xs text-foreground-subtle">
        <span>
          <span className="font-semibold text-foreground-muted">
            {nonEmptyCount}
          </span>
          {" / "}
          {rows.length} filas con datos
          {metadata.includeHeader && (
            <>
              {" "}
              <span className="text-foreground-subtle">
                (se emitirá un header automáticamente)
              </span>
            </>
          )}
        </span>
        <span className="font-mono">
          delimiter:{" "}
          <span className="rounded bg-background-raised px-1.5 py-0.5 text-foreground">
            {metadata.delimiter === "|" ? "pipe (|)" : "coma (,)"}
          </span>
        </span>
      </div>

      {/* Tabla scrollable horizontalmente — crítico para user(15) + store(9) + MH(6). */}
      <div
        className={clsx(
          "overflow-x-auto rounded-2xl border border-border-contrast",
          "bg-background-sunken/40",
        )}
      >
        <table className="w-full border-collapse text-sm">
          <thead>
            <tr className="border-b border-border-contrast bg-background-raised/40">
              <th
                scope="col"
                className="w-10 px-3 py-2 text-left text-xs font-semibold uppercase tracking-wider text-foreground-subtle"
                aria-label="Número de fila"
              >
                #
              </th>
              {metadata.columns.map((col) => (
                <th
                  key={col.key}
                  scope="col"
                  className="px-3 py-2 text-left text-xs font-semibold uppercase tracking-wider text-foreground-muted"
                  title={col.hint}
                >
                  {col.label}
                  {col.required && (
                    <span
                      aria-label="Obligatorio"
                      className="ml-0.5 text-status-danger"
                    >
                      *
                    </span>
                  )}
                </th>
              ))}
              <th
                scope="col"
                className="w-12 px-2 py-2 text-right text-xs font-semibold uppercase tracking-wider text-foreground-subtle"
                aria-label="Acción"
              >
                <span className="sr-only">Eliminar</span>
              </th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row, rowIndex) => (
              <tr
                key={rowIndex}
                className={clsx(
                  "border-b border-border-contrast-soft last:border-b-0",
                  "hover:bg-background-raised/30 transition-colors",
                )}
              >
                <td className="px-3 py-2 text-xs font-mono text-foreground-subtle">
                  {rowIndex + 1}
                </td>
                {metadata.columns.map((col) => (
                  <td key={col.key} className="px-2 py-1.5">
                    <input
                      type="text"
                      value={row[col.key] ?? ""}
                      onChange={(e) =>
                        updateCell(rowIndex, col.key, e.target.value)
                      }
                      disabled={disabled}
                      placeholder={col.placeholder}
                      title={col.hint}
                      aria-label={`Fila ${rowIndex + 1} · ${col.label}`}
                      // min-w garantiza legibilidad en scroll horizontal; w-full
                      // deja que la celda crezca si hay espacio.
                      className={clsx(
                        "w-full min-w-[8rem] rounded-lg border border-border-contrast",
                        "bg-background px-3 py-1.5 text-sm text-foreground",
                        "placeholder:text-foreground-subtle/60",
                        "focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary",
                        "disabled:opacity-50 disabled:cursor-not-allowed",
                      )}
                    />
                  </td>
                ))}
                <td className="px-2 py-1.5 text-right">
                  <button
                    type="button"
                    onClick={() => removeRow(rowIndex)}
                    disabled={disabled}
                    aria-label={`Eliminar fila ${rowIndex + 1}`}
                    title="Eliminar fila"
                    className={clsx(
                      "inline-flex h-7 w-7 items-center justify-center rounded-lg",
                      "text-foreground-subtle transition-all duration-150",
                      "hover:bg-status-danger/15 hover:text-status-danger",
                      "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-status-danger",
                      "disabled:opacity-30 disabled:cursor-not-allowed disabled:hover:bg-transparent disabled:hover:text-foreground-subtle",
                    )}
                  >
                    <svg
                      xmlns="http://www.w3.org/2000/svg"
                      viewBox="0 0 20 20"
                      fill="currentColor"
                      className="h-4 w-4"
                      aria-hidden
                    >
                      <path
                        fillRule="evenodd"
                        d="M8.75 1A2.75 2.75 0 006 3.75v.443a44.27 44.27 0 00-2.84.28.75.75 0 00-.164 1.482l.065.014.145 11.25A2.75 2.75 0 006 20h8a2.75 2.75 0 002.794-2.78l.145-11.25.065-.014a.75.75 0 00-.164-1.482 44.27 44.27 0 00-2.84-.28V3.75A2.75 2.75 0 0011.25 1h-2.5zM10 4c.84 0 1.673.025 2.5.075V3.75c0-.69-.56-1.25-1.25-1.25h-2.5c-.69 0-1.25.56-1.25 1.25v.325C8.327 4.025 9.16 4 10 4zM8.58 7.72a.75.75 0 00-1.5.06l.3 7.5a.75.75 0 101.5-.06l-.3-7.5zm4.34.06a.75.75 0 10-1.5-.06l-.3 7.5a.75.75 0 101.5.06l.3-7.5z"
                        clipRule="evenodd"
                      />
                    </svg>
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="mt-4 flex items-center justify-between gap-3">
        <Button
          type="button"
          variant="secondary"
          size="sm"
          onClick={addRow}
          disabled={disabled}
        >
          + Añadir fila
        </Button>
        <p className="text-xs text-foreground-subtle">
          <span className="text-status-danger">*</span> campo obligatorio ·
          filas vacías se ignoran al enviar
        </p>
      </div>

      {validationErrors && validationErrors.length > 0 && (
        <div
          role="alert"
          className={clsx(
            "mt-4 rounded-xl border border-status-danger/40 bg-status-danger/10",
            "px-4 py-3 text-sm text-status-danger",
          )}
        >
          <p className="font-semibold">
            Corrige {validationErrors.length === 1 ? "este error" : "estos errores"} antes de enviar:
          </p>
          <ul className="mt-1 list-disc space-y-0.5 pl-5">
            {validationErrors.map((err, i) => (
              <li key={i}>{err}</li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
