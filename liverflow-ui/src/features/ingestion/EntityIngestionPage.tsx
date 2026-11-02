import { useCallback, useMemo, useState } from "react";
import { Link, Navigate, useParams } from "react-router-dom";
import { useGetSupportedEntitiesQuery, useIngestEntityMutation } from "@/api/entityCompiler";
import { Button } from "@/components/ui/Button";
import { Card, CardBody } from "@/components/ui/Card";
import { Spinner } from "@/components/ui/Spinner";
import { FileDropZone } from "@/features/ingestion/components/FileDropZone";
import {
  IngestionTabs,
  type IngestionTab,
  type IngestionTabId,
} from "@/features/ingestion/components/IngestionTabs";
import { ManualEntryGrid } from "@/features/ingestion/components/ManualEntryGrid";
import { IngestionResult } from "@/features/ingestion/components/IngestionResult";
import {
  createEmptyRow,
  resolveEntityMetadata,
  serializeManualRows,
  validateManualRows,
  type ManualEntryRow,
} from "@/features/ingestion/entityMetadata";

/**
 * Página de ingesta de una entidad específica. Soporta 2 modos vía tabs:
 *   1. **Subir archivo** — flujo original con `FileDropZone`.
 *   2. **Escribir manualmente** — grilla editable (`ManualEntryGrid`) que
 *      serializa a DAT/CSV en formato nativo del backend y lo envía como si
 *      fuera un archivo (Blob → File).
 *
 * Ambos modos comparten:
 *   - El toggle "Enviar al Estate Manager" (default **true**).
 *   - El botón "Ingestar".
 *   - El `IngestionResult` que muestra success/error.
 *
 * Valida que `entity` del path exista en la lista del backend; si no, redirige
 * a `/ingestion`. Si la entidad existe pero no está en {@link KNOWN_ENTITIES},
 * el tab manual se desactiva (sin schema local).
 */

/**
 * Nombre sugerido para el File virtual que se construye desde las filas del
 * grid. Útil para que el logging del backend muestre algo descriptivo
 * ("exchangerate-manual.dat" en vez de "blob"). Pura — testeable.
 */
export function buildManualFileName(entity: string, extension: string): string {
  const safe = entity.replace(/[^a-z0-9_-]/gi, "") || "entity";
  return `${safe}-manual.${extension}`;
}

export function EntityIngestionPage() {
  const { entity } = useParams<{ entity: string }>();
  const safeEntity = (entity ?? "").toLowerCase();

  const { data: supported, isLoading, isError } = useGetSupportedEntitiesQuery();
  const [ingestEntity, mutationState] = useIngestEntityMutation();

  const metadata = useMemo(() => resolveEntityMetadata(safeEntity), [safeEntity]);

  // ─────────────────────────────────────────────────────────────────────────
  // Modo activo + estado por modo (file / form)
  // ─────────────────────────────────────────────────────────────────────────
  const hasManualSchema = metadata.columns.length > 0;
  const [mode, setMode] = useState<IngestionTabId>("file");

  const [file, setFile] = useState<File | null>(null);
  // Seedeamos con 1 fila vacía para que el usuario siempre tenga dónde escribir
  // sin tener que clickear "Añadir fila" primero.
  const [rows, setRows] = useState<ManualEntryRow[]>(() => [createEmptyRow(metadata)]);

  // Toggle "Enviar al Estate Manager" default a `true` por decisión del PO:
  // el caso dominante es ingesta end-to-end; el usuario que sólo quiere
  // generar XML puede desmarcar antes de enviar.
  const [postToEnactor, setPostToEnactor] = useState(true);

  // ─────────────────────────────────────────────────────────────────────────
  // Validación por modo (se evalúa en cada render; cheap porque son arrays
  // pequeños). Determina si el botón "Ingestar" se habilita.
  // ─────────────────────────────────────────────────────────────────────────
  const formValidation = useMemo(
    () => validateManualRows(rows, metadata),
    [rows, metadata],
  );

  const canSubmit =
    !mutationState.isLoading &&
    (mode === "file" ? file !== null : formValidation.ok);

  const handleSubmit = useCallback(() => {
    if (!safeEntity) return;

    if (mode === "file") {
      if (!file) return;
      void ingestEntity({ entity: safeEntity, file, post: postToEnactor });
      return;
    }

    // mode === "form": serializar filas, crear File virtual, enviar.
    if (!formValidation.ok) return;
    const text = serializeManualRows(rows, metadata);
    const blob = new Blob([text], { type: "text/plain" });
    const virtualFile = new File(
      [blob],
      buildManualFileName(safeEntity, metadata.defaultExtension),
      { type: "text/plain" },
    );
    void ingestEntity({ entity: safeEntity, file: virtualFile, post: postToEnactor });
  }, [
    mode,
    file,
    rows,
    metadata,
    formValidation.ok,
    postToEnactor,
    safeEntity,
    ingestEntity,
  ]);

  // ─────────────────────────────────────────────────────────────────────────
  // Early returns
  // ─────────────────────────────────────────────────────────────────────────
  if (!safeEntity) {
    return <Navigate to="/ingestion" replace />;
  }

  if (isLoading) {
    return (
      <div className="flex items-center justify-center py-20">
        <Spinner className="h-10 w-10" label="Cargando entidad" />
      </div>
    );
  }

  if (!isError && supported && !supported.includes(safeEntity)) {
    return <Navigate to="/ingestion" replace />;
  }

  const resultStatus = mutationState.isLoading
    ? "loading"
    : mutationState.isSuccess
      ? "success"
      : mutationState.isError
        ? "error"
        : "idle";

  // Tabs config: el manual se deshabilita si no hay schema para la entidad.
  const tabs: IngestionTab[] = [
    {
      id: "file",
      label: "Subir archivo",
      icon: (
        <svg
          xmlns="http://www.w3.org/2000/svg"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
          className="h-4 w-4"
        >
          <path d="M17 18a4 4 0 0 0-.9-7.9A5 5 0 0 0 6 10a5 5 0 0 0 .6 10H17z" />
          <path d="M12 12v8" />
          <path d="M8 16l4-4 4 4" />
        </svg>
      ),
    },
    {
      id: "form",
      label: "Escribir manualmente",
      disabled: !hasManualSchema,
      disabledHint: "Esta entidad no tiene schema local",
      icon: (
        <svg
          xmlns="http://www.w3.org/2000/svg"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
          className="h-4 w-4"
        >
          <path d="M3 9h18M3 15h18M9 3v18" />
        </svg>
      ),
    },
  ];

  return (
    <div className="mx-auto max-w-5xl">
      <nav className="mb-4 text-xs text-foreground-subtle" aria-label="Breadcrumb">
        <Link to="/" className="hover:text-primary-light">
          Inicio
        </Link>
        <span className="mx-2">›</span>
        <Link to="/ingestion" className="hover:text-primary-light">
          Ingesta Manual
        </Link>
        <span className="mx-2">›</span>
        <span className="text-foreground-muted">{metadata.humanName}</span>
      </nav>

      <header className="mb-8 flex items-start gap-4">
        <div
          aria-hidden
          className="flex h-16 w-16 shrink-0 items-center justify-center rounded-2xl bg-gradient-primary text-foreground-onPrimary text-3xl shadow-neon-sm"
        >
          <span>{metadata.shortIcon}</span>
        </div>
        <div>
          <h1 className="text-3xl font-bold tracking-tight text-foreground">
            {metadata.humanName}
          </h1>
          <p className="mt-1 text-xs font-mono uppercase tracking-wider text-foreground-subtle">
            {metadata.format} · entity={safeEntity}
          </p>
          <p className="mt-3 text-base text-foreground-muted">
            {metadata.description}
          </p>
        </div>
      </header>

      <Card variant="glass" className="mb-6">
        <CardBody className="space-y-6">
          <IngestionTabs
            tabs={tabs}
            activeTab={mode}
            onTabChange={setMode}
          />

          {/* Panel: Subir archivo (default) */}
          {mode === "file" && (
            <div
              role="tabpanel"
              id="ingestion-panel-file"
              aria-labelledby="ingestion-tab-file"
            >
              <FileDropZone
                file={file}
                onFileSelected={setFile}
                onClear={() => setFile(null)}
                hint={metadata.fileHint}
                accept={`.${metadata.defaultExtension},.csv,.dat,.txt`}
                disabled={mutationState.isLoading}
              />
            </div>
          )}

          {/* Panel: Escribir manualmente */}
          {mode === "form" && (
            <div
              role="tabpanel"
              id="ingestion-panel-form"
              aria-labelledby="ingestion-tab-form"
            >
              <ManualEntryGrid
                metadata={metadata}
                rows={rows}
                onRowsChange={setRows}
                disabled={mutationState.isLoading}
                // Sólo mostramos errores si YA hay al menos una fila con datos,
                // así el usuario recién llegado no ve un alert rojo gratis.
                validationErrors={
                  formValidation.nonEmptyRowCount > 0 && !formValidation.ok
                    ? formValidation.errors
                    : undefined
                }
              />
            </div>
          )}

          {/* Controles comunes a ambos modos — separados por un divider */}
          <div className="flex flex-wrap items-start justify-between gap-4 border-t border-border-contrast-soft pt-5">
            <label className="flex items-start gap-3 cursor-pointer group max-w-md">
              <input
                type="checkbox"
                checked={postToEnactor}
                onChange={(e) => setPostToEnactor(e.target.checked)}
                disabled={mutationState.isLoading}
                className="mt-1 h-4 w-4 shrink-0 rounded border-border-contrast bg-background-sunken text-primary focus:ring-primary focus:ring-offset-background"
              />
              <div>
                <span className="text-sm font-semibold text-foreground">
                  Enviar al Estate Manager
                </span>
                <p className="text-xs text-foreground-muted mt-0.5">
                  Activado por default. El XML generado se posteará al
                  API_ENACTOR_URL configurado en el compiler. Desmárcalo para
                  sólo generar el XML sin postearlo.
                </p>
              </div>
            </label>

            <Button
              type="button"
              variant="primary"
              onClick={handleSubmit}
              disabled={!canSubmit}
              aria-label={
                mode === "file" ? "Ingestar archivo" : "Ingestar filas"
              }
            >
              {mutationState.isLoading ? "Ingestando…" : "Ingestar"}
            </Button>
          </div>
        </CardBody>
      </Card>

      <IngestionResult
        entity={safeEntity}
        status={resultStatus}
        xml={mutationState.data?.xml}
        postedToEnactor={mutationState.data?.postedToEnactor}
        error={mutationState.error}
      />
    </div>
  );
}
