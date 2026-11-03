import { useState } from "react";
import { Link, useParams, useSearchParams } from "react-router-dom";
import {
  extractErrorMessage,
  isNotFound,
  useGetItemByFileNameQuery,
  useGetRunItemDetailQuery,
  useGetRunItemSkusQuery,
  useLazyGetRunItemBatchXmlQuery,
} from "@/api/apiSlice";
import type {
  PipelineItemResponse,
  PriceBatchXmlResponse,
  PriceChannelDetail,
  PriceSkuDetail,
} from "@/api/types";
import { Button } from "@/components/ui/Button";
import { Card, CardAccentBar, CardBody, CardHeader, CardTitle } from "@/components/ui/Card";
import { CodeBlock } from "@/components/ui/CodeBlock";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorBanner } from "@/components/ui/ErrorBanner";
import { ItemStatusBadge } from "@/components/ui/Badge";
import { KeyValueTable } from "@/components/ui/KeyValueTable";
import { Spinner } from "@/components/ui/Spinner";
import { NotFound } from "@/components/layout/NotFound";
import { useGlobalErrorToast } from "@/features/toast/useGlobalErrorToast";
import { copyToClipboard } from "@/utils/clipboard";
import { formatRelative, formatUtc } from "@/utils/formatTimestamp";
import { prettyPrintXml } from "@/utils/prettyPrint";

export interface BatchMetadataSummary {
  rootElement: string;
  itemElement: string;
  skuCount: number;
  skus: string[];
}

/**
 * Determina si un `PipelineItemResponse` corresponde a un lote XML (`<Batch>`).
 */
export function isBatchItem(
  item: PipelineItemResponse | null | undefined,
): boolean {
  const data = item?.parsed?.data;
  if (!data) return false;
  return (
    data.isBatch === true ||
    data.isBatch === "true" ||
    data.rootElement === "Batch"
  );
}

/**
 * Extrae metadatos normalizados del bloque `item.parsed.data` de un lote.
 */
export function extractBatchMetadata(
  data: Record<string, unknown> | null | undefined,
): BatchMetadataSummary {
  if (!data) {
    return {
      rootElement: "Batch",
      itemElement: "productPrice",
      skuCount: 0,
      skus: [],
    };
  }
  const rawSkus = Array.isArray(data.skus)
    ? data.skus.map((s) => String(s))
    : [];
  const rawCount =
    typeof data.skuCount === "number"
      ? data.skuCount
      : typeof data.skuCount === "string" && !Number.isNaN(Number(data.skuCount))
        ? Number(data.skuCount)
        : rawSkus.length;

  return {
    rootElement:
      typeof data.rootElement === "string" && data.rootElement
        ? data.rootElement
        : "Batch",
    itemElement:
      typeof data.itemElement === "string" && data.itemElement
        ? data.itemElement
        : "productPrice",
    skuCount: rawCount,
    skus: rawSkus,
  };
}

/**
 * Formatea centavos (`priceCents`) y moneda (`currencyId`) de forma legible
 * conservando el valor crudo en centavos para trazabilidad.
 */
export function formatPriceCents(
  priceCents: number | null | undefined,
  currencyId?: string | null,
): string {
  if (priceCents === null || priceCents === undefined || Number.isNaN(priceCents)) {
    return "—";
  }
  const currency = currencyId || "MXN";
  const major = (priceCents / 100).toFixed(2);
  return `$${major} ${currency} (${priceCents} cts)`;
}

function renderChannelCell(channel: PriceChannelDetail | null | undefined, label: string) {
  if (!channel) {
    return <span className="text-xs text-foreground-subtle">Sin {label}</span>;
  }
  return (
    <div className="flex flex-col gap-0.5 text-xs">
      <span className="font-mono font-semibold text-foreground">
        {formatPriceCents(channel.priceCents, channel.currencyId)}
      </span>
      <span className="text-foreground-muted">
        rev: <span className="font-mono">{channel.revision ?? "—"}</span> · estado:{" "}
        <span className="font-semibold">{channel.publicationState ?? "—"}</span>
      </span>
      <span className="text-foreground-subtle">
        inicio: {channel.startDate ? formatUtc(channel.startDate) : "—"} · fin:{" "}
        {channel.endDate ? formatUtc(channel.endDate) : "sin fin"}
      </span>
    </div>
  );
}

export interface BatchSkusSectionProps {
  batchMeta: BatchMetadataSummary;
  skus: PriceSkuDetail[];
  isLoading: boolean;
  errorMessage?: string | null;
}

export function BatchSkusSection({
  batchMeta,
  skus,
  isLoading,
  errorMessage,
}: BatchSkusSectionProps) {
  return (
    <Card data-testid="batch-skus-card">
      <CardHeader>
        <div className="flex items-center gap-3">
          <CardAccentBar />
          <CardTitle>Precios individuales del lote ({batchMeta.itemElement})</CardTitle>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
            {batchMeta.skuCount.toLocaleString()} SKUs en batch
          </span>
        </div>
      </CardHeader>
      <CardBody className="flex flex-col gap-4">
        {batchMeta.skus.length > 0 && (
          <div className="flex flex-wrap items-center gap-1.5">
            <span className="text-xs font-semibold uppercase tracking-wide text-foreground-subtle mr-1">
              SKUs:
            </span>
            {batchMeta.skus.map((sku) => (
              <span
                key={sku}
                className="rounded-md bg-background-sunken border border-border-contrast-soft px-2 py-0.5 font-mono text-xs text-foreground"
              >
                {sku}
              </span>
            ))}
          </div>
        )}

        {isLoading ? (
          <div className="flex items-center justify-center py-8">
            <Spinner />
          </div>
        ) : errorMessage ? (
          <ErrorBanner
            title="No se pudieron cargar los SKUs del lote"
            message={errorMessage}
          />
        ) : skus.length === 0 ? (
          <EmptyState
            title="Sin documentos de precios individuales"
            description="No se encontraron documentos para los SKUs de este lote en la colección prices."
          />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full text-left border-collapse text-xs">
              <thead>
                <tr className="border-b border-border-contrast-soft text-foreground-subtle uppercase tracking-wider text-[11px]">
                  <th className="py-2.5 px-3">SKU</th>
                  <th className="py-2.5 px-3">Activo</th>
                  <th className="py-2.5 px-3">Canal EPL</th>
                  <th className="py-2.5 px-3">Canal EPLF</th>
                  <th className="py-2.5 px-3">Actualizado</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-border-contrast-soft">
                {skus.map((skuDoc) => (
                  <tr key={skuDoc.sku} data-testid={`batch-sku-row-${skuDoc.sku}`}>
                    <td className="py-3 px-3 font-mono font-semibold text-foreground align-top">
                      {skuDoc.sku}
                    </td>
                    <td className="py-3 px-3 align-top">
                      <span
                        className={
                          skuDoc.active
                            ? "inline-flex rounded-full bg-status-success/15 px-2.5 py-0.5 text-[11px] font-semibold text-status-success"
                            : "inline-flex rounded-full bg-foreground-subtle/15 px-2.5 py-0.5 text-[11px] font-semibold text-foreground-muted"
                        }
                      >
                        {skuDoc.active ? "Activo" : "Inactivo"}
                      </span>
                    </td>
                    <td className="py-3 px-3 align-top">
                      {renderChannelCell(skuDoc.epl, "EPL")}
                    </td>
                    <td className="py-3 px-3 align-top">
                      {renderChannelCell(skuDoc.eplf, "EPLF")}
                    </td>
                    <td className="py-3 px-3 align-top text-foreground-muted">
                      {skuDoc.updatedAt ? formatUtc(skuDoc.updatedAt) : "—"}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </CardBody>
    </Card>
  );
}

export interface BatchXmlOnDemandSectionProps {
  batchXml: PriceBatchXmlResponse | null | undefined;
  isLoading: boolean;
  errorMessage?: string | null;
  copied: boolean;
  onLoadXml: () => void;
  onCopyXml: () => void;
}

export function BatchXmlOnDemandSection({
  batchXml,
  isLoading,
  errorMessage,
  copied,
  onLoadXml,
  onCopyXml,
}: BatchXmlOnDemandSectionProps) {
  const prettyXml = batchXml?.xmlContent
    ? prettyPrintXml(batchXml.xmlContent)
    : "";

  return (
    <Card data-testid="batch-xml-card">
      <CardHeader>
        <div className="flex items-center gap-3">
          <CardAccentBar />
          <CardTitle>XML del batch (bajo demanda)</CardTitle>
        </div>
        <div className="flex items-center gap-2">
          {batchXml?.xmlContent && (
            <Button variant="ghost" size="sm" onClick={onCopyXml}>
              {copied ? "Copiado ✓" : "Copiar XML"}
            </Button>
          )}
          <Button
            variant="secondary"
            size="sm"
            onClick={onLoadXml}
            disabled={isLoading}
            data-testid="load-batch-xml-btn"
          >
            {isLoading
              ? "Cargando XML..."
              : batchXml
                ? "Recargar XML del batch"
                : "Ver XML del batch"}
          </Button>
        </div>
      </CardHeader>
      <CardBody>
        {errorMessage && (
          <ErrorBanner
            title="No se pudo cargar el XML del lote"
            message={errorMessage}
            className="mb-3"
          />
        )}
        {batchXml?.xmlContent ? (
          <CodeBlock content={prettyXml} language="xml" />
        ) : (
          <EmptyState
            title="XML bajo demanda"
            description="El XML completo del lote se almacena únicamente en priceBatches para no duplicarlo en pipelineEvents. Pulsa «Ver XML del batch» para consultarlo."
          />
        )}
      </CardBody>
    </Card>
  );
}

export function ItemDetail() {
  const params = useParams<{ correlationId?: string; fileName: string }>();
  const [searchParams] = useSearchParams();
  // React Router v6 permite dots dentro de `:param`, así que la extensión
  // `.xml` llega intacta en `params.fileName`.
  const fileName = params.fileName ?? "";
  const routeCorrelationId =
    params.correlationId ?? searchParams.get("correlationId") ?? "";

  const runItemQuery = useGetRunItemDetailQuery(
    { correlationId: routeCorrelationId, fileName },
    { skip: !fileName || !routeCorrelationId },
  );

  const legacyItemQuery = useGetItemByFileNameQuery(fileName, {
    skip: !fileName || Boolean(routeCorrelationId),
  });

  const query = routeCorrelationId ? runItemQuery : legacyItemQuery;

  useGlobalErrorToast({
    refetch: () => void query.refetch(),
    error: query.error,
    isError: query.isError,
  });

  const item = query.data;
  const effectiveCorrelationId =
    routeCorrelationId || item?.correlationId || "";
  const isBatch = isBatchItem(item);

  const skusQuery = useGetRunItemSkusQuery(
    {
      correlationId: effectiveCorrelationId,
      fileName: item?.fileName ?? fileName,
    },
    {
      skip: !item || !isBatch || !effectiveCorrelationId,
    },
  );

  const [
    triggerBatchXml,
    {
      data: batchXmlData,
      isFetching: isBatchXmlLoading,
      isError: isBatchXmlError,
      error: batchXmlError,
    },
  ] = useLazyGetRunItemBatchXmlQuery();

  const [copiedXml, setCopiedXml] = useState(false);

  if (!fileName) {
    return (
      <NotFound
        title="fileName ausente"
        message="La URL no contiene un fileName válido."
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
        title="Item no encontrado"
        message={extractErrorMessage(query.error)}
      />
    );
  }

  if (!item) {
    return (
      <ErrorBanner
        title="No se pudo cargar el item"
        message={extractErrorMessage(query.error)}
      />
    );
  }

  const batchMeta = extractBatchMetadata(item.parsed?.data);

  const handleLoadBatchXml = () => {
    if (!effectiveCorrelationId) return;
    void triggerBatchXml({
      correlationId: effectiveCorrelationId,
      fileName: item.fileName,
    });
  };

  const handleCopyBatchXml = async () => {
    if (!batchXmlData?.xmlContent) return;
    try {
      await copyToClipboard(prettyPrintXml(batchXmlData.xmlContent));
      setCopiedXml(true);
      setTimeout(() => setCopiedXml(false), 2000);
    } catch {
      // ignore clipboard error in non-secure contexts
    }
  };

  return (
    <div className="flex flex-col gap-6">
      <div>
        <div className="flex items-center gap-3 text-xs font-semibold text-foreground-muted">
          <Link to="/" className="transition-colors hover:text-primary">
            ← Runs
          </Link>
          {effectiveCorrelationId && (
            <>
              <span className="text-foreground-subtle">·</span>
              <Link
                to={`/monitoring/runs/${encodeURIComponent(effectiveCorrelationId)}`}
                className="font-mono transition-colors hover:text-primary"
              >
                {effectiveCorrelationId}
              </Link>
            </>
          )}
        </div>
      </div>

      <Card variant="hero" className="p-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="min-w-0">
            <span className="text-[11px] font-semibold uppercase tracking-widest text-white/90">
              {isBatch ? "item batch xml" : "item xml"}
            </span>
            <h1 className="mt-1 text-2xl font-bold tracking-tight text-foreground-onPrimary break-all">
              {item.fileName}
            </h1>
            <div className="mt-3 flex flex-wrap items-center gap-3 text-sm text-white/85">
              <ItemStatusBadge status={item.status} />
              {item.entity && <span>entity: {item.entity}</span>}
              {isBatch && (
                <span>
                  lote: {batchMeta.skuCount} {batchMeta.itemElement}
                </span>
              )}
              {item.updatedAt && (
                <span>
                  actualizado{" "}
                  <span className="font-semibold text-foreground-onPrimary">
                    {formatRelative(item.updatedAt)}
                  </span>
                </span>
              )}
            </div>
          </div>
          {effectiveCorrelationId && (
            <Link to={`/monitoring/runs/${encodeURIComponent(effectiveCorrelationId)}`}>
              <Button variant="secondary" size="md" className="!bg-background-raised !text-primary hover:!bg-background-raised/90">
                Ver run padre
              </Button>
            </Link>
          )}
        </div>
      </Card>

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>{isBatch ? "Resumen del lote parseado" : "XML parseado"}</CardTitle>
          </div>
          <div className="flex items-center gap-2">
            {item.parsed?.publishedAt && (
              <span className="rounded-full bg-primary-soft px-3 py-1 text-[11px] font-semibold uppercase tracking-wide text-primary">
                publishedAt {formatUtc(item.parsed.publishedAt)}
              </span>
            )}
            {item.parsed &&
              (item.parsed.eventId ? (
                <Link to={`/events/${item.parsed.eventId}`}>
                  <Button variant="ghost" size="sm">
                    Ver evento Pub/Sub ↗
                  </Button>
                </Link>
              ) : (
                <Button
                  variant="ghost"
                  size="sm"
                  disabled
                  title="XML parseado sin pointer al evento (item legacy)"
                >
                  Ver evento Pub/Sub ↗
                </Button>
              ))}
          </div>
        </CardHeader>
        <CardBody className="px-0 py-0">
          <KeyValueTable
            data={item.parsed?.data ?? null}
            emptyMessage="El worker-parser todavía no ha publicado este XML."
          />
        </CardBody>
      </Card>

      {isBatch && effectiveCorrelationId && (
        <>
          <BatchSkusSection
            batchMeta={batchMeta}
            skus={skusQuery.data ?? []}
            isLoading={skusQuery.isLoading}
            errorMessage={
              skusQuery.isError ? extractErrorMessage(skusQuery.error) : null
            }
          />
          <BatchXmlOnDemandSection
            batchXml={batchXmlData}
            isLoading={isBatchXmlLoading}
            errorMessage={
              isBatchXmlError ? extractErrorMessage(batchXmlError) : null
            }
            copied={copiedXml}
            onLoadXml={handleLoadBatchXml}
            onCopyXml={() => void handleCopyBatchXml()}
          />
        </>
      )}

      <Card>
        <CardHeader>
          <div className="flex items-center gap-3">
            <CardAccentBar />
            <CardTitle>Responses</CardTitle>
          </div>
          <span className="rounded-full bg-primary-soft px-3 py-1 text-xs font-semibold text-primary">
            {item.responseCount.toLocaleString()} total
          </span>
        </CardHeader>
        <CardBody>
          {item.responses.length === 0 ? (
            <EmptyState
              title="Sin respuestas aún"
              description="El worker-messaging todavía no ha recibido ACK para este XML."
            />
          ) : (
            <ul className="divide-y divide-border-contrast-soft">
              {item.responses.map((r) => (
                <li
                  key={r.messageId}
                  className="flex flex-wrap items-center justify-between gap-3 py-3"
                >
                  <div className="flex flex-col text-xs">
                    <span className="font-mono text-foreground">
                      {r.messageId}
                    </span>
                    <span className="text-foreground-subtle">
                      publishedAt {formatUtc(r.publishedAt)} ·{" "}
                      {formatRelative(r.publishedAt)}
                    </span>
                  </div>
                  <div className="flex items-center gap-3">
                    <span className="font-mono text-xs text-foreground-muted">
                      acceptedCount:{" "}
                      <span className="font-semibold text-foreground">
                        {r.acceptedCount ?? "—"}
                      </span>
                    </span>
                    {r.eventId ? (
                      <Link to={`/events/${r.eventId}`}>
                        <Button variant="ghost" size="sm">
                          Ver response cruda ↗
                        </Button>
                      </Link>
                    ) : (
                      <Button
                        variant="ghost"
                        size="sm"
                        disabled
                        title="Response sin pointer al evento (entrada legacy)"
                      >
                        Ver response cruda ↗
                      </Button>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
        </CardBody>
      </Card>
    </div>
  );
}
