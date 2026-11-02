import { clsx } from "clsx";
import { useCallback, useState } from "react";
import { Button } from "@/components/ui/Button";
import { Card, CardBody, CardHeader, CardTitle } from "@/components/ui/Card";
import { CodeBlock } from "@/components/ui/CodeBlock";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { Spinner } from "@/components/ui/Spinner";
import {
  buildSuggestedDownloadName,
  formatFileSize,
  XML_INLINE_RENDER_THRESHOLD,
} from "@/features/ingestion/entityMetadata";
import {
  type EntityCompilerErrorBody,
  isCompilerBadRequest,
  isCompilerBusinessError,
  isCompilerNetworkError,
  isCompilerNotFound,
  isCompilerPostFailure,
  isCompilerUnauthorized,
  extractCompilerErrorMessage,
} from "@/api/entityCompiler";

export type IngestionStatus = "idle" | "loading" | "success" | "error";

export interface IngestionResultProps {
  entity: string;
  status: IngestionStatus;
  xml?: string;
  postedToEnactor?: boolean;
  error?: unknown;
  /** Permite personalizar el momento del timestamp del download (tests). */
  nowProvider?: () => Date;
}

/**
 * Clasifica el error en una etiqueta UI estable. Pura, usada por el componente
 * y testeada aparte para pin del contrato.
 */
export function classifyIngestionError(
  err: unknown,
):
  | "notFound"
  | "badRequest"
  | "unauthorized"
  | "business"
  | "postFailure"
  | "network"
  | "server" {
  if (isCompilerNotFound(err)) return "notFound";
  if (isCompilerUnauthorized(err)) return "unauthorized";
  if (isCompilerBadRequest(err)) return "badRequest";
  if (isCompilerBusinessError(err)) return "business";
  if (isCompilerPostFailure(err)) return "postFailure";
  if (isCompilerNetworkError(err)) return "network";
  return "server";
}

/**
 * Decide si el XML cabe inline (<500k) o si debe mostrarse solo placeholder
 * + botón de descarga. Puro para test.
 */
export function shouldRenderInline(xml: string | undefined): boolean {
  if (!xml) return false;
  return xml.length <= XML_INLINE_RENDER_THRESHOLD;
}

export function IngestionResult({
  entity,
  status,
  xml,
  postedToEnactor,
  error,
  nowProvider,
}: IngestionResultProps) {
  const [copied, setCopied] = useState(false);

  const handleCopy = useCallback(async () => {
    if (!xml) return;
    try {
      await navigator.clipboard.writeText(xml);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      // Clipboard puede fallar en sandboxed iframes; fail silent.
    }
  }, [xml]);

  const handleDownload = useCallback(() => {
    if (!xml) return;
    const blob = new Blob([xml], { type: "application/xml" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = buildSuggestedDownloadName(entity, nowProvider?.());
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  }, [entity, xml, nowProvider]);

  if (status === "idle") return null;

  if (status === "loading") {
    return (
      <Card variant="glass" className={clsx("mt-6")}>
        <CardBody className="flex items-center gap-4 py-8">
          <Spinner />
          <div>
            <p className="text-base font-semibold text-foreground">
              Procesando archivo…
            </p>
            <p className="text-sm text-foreground-muted">
              Convirtiendo a XML y
              {postedToEnactor ? " enviando al Estate Manager" : " generando el output"}.
            </p>
          </div>
        </CardBody>
      </Card>
    );
  }

  if (status === "error") {
    const kind = classifyIngestionError(error);
    const msg = extractCompilerErrorMessage(error);

    if (kind === "notFound") {
      return (
        <ErrorBanner
          kind="danger"
          title="Entidad no encontrada"
          message={`El compilador no reconoce "${entity}". Verifica la URL o vuelve a /ingestion.`}
          className="mt-6"
        />
      );
    }
    if (kind === "unauthorized") {
      return (
        <ErrorBanner
          kind="danger"
          title="Autenticación rechazada"
          message={msg}
          className="mt-6"
        >
          <p className="mt-2 text-xs text-foreground-subtle">
            El compiler respondió 401. El token del UI debe coincidir EXACTAMENTE
            con el del backend, incluyendo el prefijo <code>Basic </code>.
            Verifica <code>VITE_ENTITY_COMPILER_AUTH_TOKEN</code> en el{" "}
            <code>.env</code> del UI y reinicia <code>npm run dev</code>.
          </p>
        </ErrorBanner>
      );
    }
    if (kind === "badRequest") {
      return (
        <ErrorBanner
          kind="warning"
          title="Request inválido"
          message={msg}
          className="mt-6"
        >
          <p className="mt-2 text-xs text-foreground-subtle">
            Verifica que el archivo no esté vacío y que respete el formato esperado.
          </p>
        </ErrorBanner>
      );
    }
    if (kind === "business") {
      return (
        <ErrorBanner
          kind="warning"
          title="Error de validación"
          message={msg}
          className="mt-6"
        >
          <p className="mt-2 text-xs text-foreground-subtle">
            Revisa el contenido del archivo contra el schema del compilador.
          </p>
        </ErrorBanner>
      );
    }
    if (kind === "postFailure") {
      // 502 — detalle estructurado del upstream Enactor.
      const body = (error as { data?: EntityCompilerErrorBody } | undefined)?.data;
      return (
        <Card variant="default" className={clsx("mt-6 border-l-4 border-l-status-danger")}>
          <CardHeader>
            <CardTitle className="text-status-danger">
              Falló el envío al Estate Manager
            </CardTitle>
          </CardHeader>
          <CardBody>
            <p className="text-sm text-foreground">{msg}</p>
            {body && (body.url || body.statusCode || body.responseBody) && (
              <dl className="mt-4 space-y-2 text-sm">
                {body.url && (
                  <div>
                    <dt className="text-xs font-semibold uppercase tracking-wider text-foreground-subtle">
                      URL
                    </dt>
                    <dd className="font-mono text-xs break-all text-foreground-muted">
                      {body.url}
                    </dd>
                  </div>
                )}
                {typeof body.statusCode === "number" && (
                  <div>
                    <dt className="text-xs font-semibold uppercase tracking-wider text-foreground-subtle">
                      Status upstream
                    </dt>
                    <dd className="font-mono text-foreground-muted">
                      {body.statusCode}
                    </dd>
                  </div>
                )}
                {body.responseBody && (
                  <div>
                    <dt className="text-xs font-semibold uppercase tracking-wider text-foreground-subtle">
                      Response body
                    </dt>
                    <dd>
                      <CodeBlock
                        content={body.responseBody}
                        language="text"
                        noWrap={false}
                        className="mt-1 text-[11px]"
                      />
                    </dd>
                  </div>
                )}
              </dl>
            )}
          </CardBody>
        </Card>
      );
    }
    if (kind === "network") {
      return (
        <ErrorBanner
          kind="danger"
          title="No se pudo contactar al compilador"
          message="Verifica que el entity-compiler esté corriendo y que ENTITY_COMPILER_CORS_ORIGINS incluya el origen del UI."
          className="mt-6"
        />
      );
    }
    return (
      <ErrorBanner
        kind="danger"
        title="Error del compilador"
        message={msg}
        className="mt-6"
      />
    );
  }

  // status === "success"
  if (!xml) {
    return (
      <ErrorBanner
        kind="warning"
        title="Respuesta vacía"
        message="El compilador respondió 200 pero sin cuerpo XML. Esto no debería ocurrir — reporta al equipo."
        className="mt-6"
      />
    );
  }

  const inline = shouldRenderInline(xml);
  const sizeLabel = formatFileSize(new Blob([xml]).size);

  return (
    <Card variant="default" className="mt-6">
      <CardHeader>
        <div className="flex items-center gap-3">
          <CardTitle>XML generado</CardTitle>
          {postedToEnactor && (
            <span className="inline-flex items-center gap-1 rounded-full bg-status-success-soft px-3 py-1 text-xs font-semibold text-status-success border border-status-success/30">
              <span aria-hidden>✓</span> Enviado al Estate Manager
            </span>
          )}
        </div>
        <div className="flex items-center gap-2">
          <Button
            type="button"
            variant="ghost"
            size="sm"
            onClick={handleCopy}
            aria-label="Copiar XML al portapapeles"
          >
            {copied ? "Copiado ✓" : "Copiar"}
          </Button>
          <Button
            type="button"
            variant="secondary"
            size="sm"
            onClick={handleDownload}
            aria-label="Descargar XML"
          >
            Descargar
          </Button>
        </div>
      </CardHeader>
      <CardBody>
        <p className="mb-3 text-xs text-foreground-subtle">
          {sizeLabel} ·{" "}
          {inline
            ? "renderizado inline abajo"
            : `demasiado grande para render inline (umbral ${XML_INLINE_RENDER_THRESHOLD.toLocaleString()} chars); usa "Descargar"`}
        </p>
        {inline ? (
          <CodeBlock content={xml} language="xml" noWrap={false} />
        ) : (
          <div className="rounded-xl border border-border-contrast-soft bg-background-sunken p-6 text-center">
            <p className="text-sm text-foreground-muted">
              XML generado ({sizeLabel}). Haz click en "Descargar" para abrirlo
              en tu editor.
            </p>
          </div>
        )}
      </CardBody>
    </Card>
  );
}
