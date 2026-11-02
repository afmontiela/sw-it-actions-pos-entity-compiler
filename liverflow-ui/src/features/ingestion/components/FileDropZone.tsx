import { clsx } from "clsx";
import { useCallback, useRef, useState } from "react";
import type { ChangeEvent, DragEvent } from "react";
import { Button } from "@/components/ui/Button";
import { formatFileSize } from "@/features/ingestion/entityMetadata";

export interface FileDropZoneProps {
  file: File | null;
  onFileSelected: (file: File) => void;
  onClear: () => void;
  /** Hint sobre el formato esperado — se muestra bajo el drop zone. */
  hint?: string;
  /** Accept string del `<input type=file>`. Default: `.csv,.dat,.txt`. */
  accept?: string;
  className?: string;
  disabled?: boolean;
}

/**
 * Clases del contenedor exterior del drop zone. Puras para unit test.
 * `isDragging` triggerea un highlight del borde + glow.
 */
export function dropZoneContainerClasses(
  isDragging: boolean,
  disabled: boolean,
  hasFile: boolean,
): string {
  return clsx(
    "relative rounded-2xl border-2 border-dashed transition-all duration-200",
    "p-8 text-center",
    hasFile
      ? "bg-background-raised border-primary/40 shadow-neon-sm"
      : "bg-background-sunken/60 border-border-contrast",
    isDragging && !disabled && "border-primary bg-primary-soft shadow-lift",
    disabled && "opacity-60 cursor-not-allowed",
  );
}

/**
 * Drag & drop + file picker con estado visual.
 * - Vacío: zona grande con icon + instrucciones + botón "Seleccionar archivo".
 * - Con archivo: card con filename + size + extension + botones "Reemplazar"
 *   y "Quitar".
 *
 * Un drop con múltiples archivos solo acepta el primero (consistente con el
 * patrón del backend donde cada POST ingesta un archivo).
 */
export function FileDropZone({
  file,
  onFileSelected,
  onClear,
  hint,
  accept = ".csv,.dat,.txt",
  className,
  disabled = false,
}: FileDropZoneProps) {
  const [isDragging, setIsDragging] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);

  const handleFile = useCallback(
    (f: File | null | undefined) => {
      if (!f) return;
      onFileSelected(f);
    },
    [onFileSelected],
  );

  const handleInputChange = useCallback(
    (ev: ChangeEvent<HTMLInputElement>) => {
      handleFile(ev.target.files?.[0]);
      // Reset del input para que seleccionar el mismo archivo dos veces
      // seguidas dispare el change event.
      ev.target.value = "";
    },
    [handleFile],
  );

  const handleDrop = useCallback(
    (ev: DragEvent<HTMLDivElement>) => {
      ev.preventDefault();
      ev.stopPropagation();
      setIsDragging(false);
      if (disabled) return;
      handleFile(ev.dataTransfer.files?.[0]);
    },
    [handleFile, disabled],
  );

  const handleDragOver = useCallback(
    (ev: DragEvent<HTMLDivElement>) => {
      ev.preventDefault();
      if (disabled) return;
      setIsDragging(true);
    },
    [disabled],
  );

  const handleDragLeave = useCallback(() => {
    setIsDragging(false);
  }, []);

  const openPicker = useCallback(() => {
    if (disabled) return;
    inputRef.current?.click();
  }, [disabled]);

  return (
    <div className={className}>
      <div
        role="region"
        aria-label="Zona para arrastrar o seleccionar archivo"
        onDrop={handleDrop}
        onDragOver={handleDragOver}
        onDragLeave={handleDragLeave}
        className={dropZoneContainerClasses(isDragging, disabled, file !== null)}
      >
        <input
          ref={inputRef}
          type="file"
          accept={accept}
          onChange={handleInputChange}
          className="sr-only"
          disabled={disabled}
          aria-label="Selector de archivo"
        />

        {!file ? (
          <div className="flex flex-col items-center gap-4">
            <div
              aria-hidden
              className="flex h-16 w-16 items-center justify-center rounded-full bg-gradient-primary text-foreground-onPrimary text-3xl shadow-neon-sm"
            >
              📂
            </div>
            <div>
              <p className="text-base font-semibold text-foreground">
                Arrastra el archivo aquí
              </p>
              <p className="mt-1 text-sm text-foreground-muted">
                o haz click en el botón para seleccionar
              </p>
            </div>
            <Button
              type="button"
              variant="primary"
              onClick={openPicker}
              disabled={disabled}
            >
              Seleccionar archivo
            </Button>
          </div>
        ) : (
          <div className="flex flex-col items-center gap-4">
            <div
              aria-hidden
              className="flex h-16 w-16 items-center justify-center rounded-xl bg-gradient-primary text-foreground-onPrimary text-3xl shadow-neon-sm"
            >
              📄
            </div>
            <div className="min-w-0 w-full">
              <p
                className="truncate text-base font-semibold text-foreground"
                title={file.name}
              >
                {file.name}
              </p>
              <p className="mt-1 text-sm text-foreground-muted">
                {formatFileSize(file.size)}
                {file.type && (
                  <>
                    <span className="mx-2 text-foreground-subtle">·</span>
                    <span className="font-mono text-xs">{file.type}</span>
                  </>
                )}
              </p>
            </div>
            <div className="flex gap-3">
              <Button
                type="button"
                variant="secondary"
                size="sm"
                onClick={openPicker}
                disabled={disabled}
              >
                Reemplazar
              </Button>
              <Button
                type="button"
                variant="ghost"
                size="sm"
                onClick={onClear}
                disabled={disabled}
              >
                Quitar
              </Button>
            </div>
          </div>
        )}
      </div>
      {hint && (
        <p className="mt-3 text-xs text-foreground-subtle">
          <span className="font-semibold text-foreground-muted">Hint:</span>{" "}
          {hint}
        </p>
      )}
    </div>
  );
}
