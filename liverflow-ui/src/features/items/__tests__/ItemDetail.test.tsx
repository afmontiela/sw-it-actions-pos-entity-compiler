import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it, vi, afterEach } from "vitest";
import {
  buildRunItemBatchXmlPath,
  buildRunItemDetailPath,
  buildRunItemSkusPath,
  fetchRunItemBatchXml,
  fetchRunItemDetail,
  fetchRunItemSkus,
} from "@/api/apiSlice";
import { LISTENER_NAMES } from "@/api/types";
import type {
  PipelineItemResponse,
  PriceBatchXmlResponse,
  PriceSkuDetail,
} from "@/api/types";
import {
  BatchSkusSection,
  BatchXmlOnDemandSection,
  extractBatchMetadata,
  formatPriceCents,
  isBatchItem,
} from "@/features/items/ItemDetail";

describe("ItemDetail batch helpers & components", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("incluye 'orchestrator-prices' en LISTENER_NAMES", () => {
    expect(LISTENER_NAMES).toContain("orchestrator-prices");
  });

  describe("isBatchItem & extractBatchMetadata", () => {
    it("detecta un item de lote cuando parsed.data.isBatch === true o rootElement === 'Batch'", () => {
      const batchItem: PipelineItemResponse = {
        fileName: "price-batch-0-0.xml",
        correlationId: "corr-prices-1",
        entity: "prices",
        parsed: {
          messageId: "msg-1",
          moduleName: "prices",
          publishedAt: "2026-10-28T17:47:34.410Z",
          eventId: "6ae23536231b37dfd914f1a0",
          data: {
            rootElement: "Batch",
            isBatch: true,
            itemElement: "productPrice",
            skuCount: 3,
            skus: ["1033795447", "1033795455", "1033795463"],
          },
        },
        responses: [],
        responseCount: 0,
        status: "ACCEPTED",
        updatedAt: "2026-10-28T17:47:35.000Z",
      };

      expect(isBatchItem(batchItem)).toBe(true);
      const meta = extractBatchMetadata(batchItem.parsed?.data);
      expect(meta).toEqual({
        rootElement: "Batch",
        itemElement: "productPrice",
        skuCount: 3,
        skus: ["1033795447", "1033795455", "1033795463"],
      });
    });

    it("retorna false para un item individual (p.ej. exchangeRate)", () => {
      const singleItem: PipelineItemResponse = {
        fileName: "exchangeRate-USD.xml",
        correlationId: "corr-exrates-1",
        entity: "exrates",
        parsed: {
          messageId: "msg-2",
          moduleName: "exrates",
          publishedAt: "2026-10-28T17:47:34.410Z",
          eventId: "6ae23536231b37dfd914f1a1",
          data: {
            rootElement: "exchangeRate",
            currencyCode: "USD",
            rate: "18.50",
          },
        },
        responses: [],
        responseCount: 0,
        status: "ACCEPTED",
        updatedAt: "2026-10-28T17:47:35.000Z",
      };

      expect(isBatchItem(singleItem)).toBe(false);
    });
  });

  describe("formatPriceCents", () => {
    it("formatea centavos a monto decimal con moneda y centavos crudos", () => {
      expect(formatPriceCents(189900, "MXN")).toBe("$1899.00 MXN (189900 cts)");
      expect(formatPriceCents(176803, "MXN")).toBe("$1768.03 MXN (176803 cts)");
      expect(formatPriceCents(null, "MXN")).toBe("—");
    });
  });

  describe("BatchSkusSection rendering", () => {
    it("renderiza la tabla de SKUs individuales con canales EPL y EPLF", () => {
      const skus: PriceSkuDetail[] = [
        {
          sku: "1033795447",
          correlationId: "corr-prices-1",
          active: true,
          createdAt: "2026-10-28T17:47:30.531Z",
          updatedAt: "2026-10-29T17:09:30.715Z",
          epl: {
            priceCents: 189900,
            currencyId: "MXN",
            startDate: "2026-10-28T00:00:00.000Z",
            endDate: null,
            priceContext: "",
            revision: 5,
            publicationState: "PUBLISHED",
            publishedAt: "2026-10-29T17:09:30.608Z",
          },
          eplf: {
            priceCents: 176803,
            currencyId: "MXN",
            startDate: "2026-10-28T00:00:00.000Z",
            endDate: null,
            priceContext: "",
            revision: 5,
            publicationState: "PUBLISHED",
            publishedAt: "2026-10-29T17:09:30.715Z",
          },
        },
      ];

      const html = renderToStaticMarkup(
        <BatchSkusSection
          batchMeta={{
            rootElement: "Batch",
            itemElement: "productPrice",
            skuCount: 3,
            skus: ["1033795447", "1033795455", "1033795463"],
          }}
          skus={skus}
          isLoading={false}
        />,
      );

      expect(html).toContain("Precios individuales del lote (productPrice)");
      expect(html).toContain("3 SKUs en batch");
      expect(html).toContain("1033795447");
      expect(html).toContain("1033795455");
      expect(html).toContain("1033795463");
      expect(html).toContain("$1899.00 MXN (189900 cts)");
      expect(html).toContain("$1768.03 MXN (176803 cts)");
      expect(html).toContain("PUBLISHED");
      expect(html).toContain("Activo");
    });
  });

  describe("BatchXmlOnDemandSection rendering", () => {
    it("muestra el botón 'Ver XML del batch' cuando aún no se ha cargado el XML", () => {
      const html = renderToStaticMarkup(
        <BatchXmlOnDemandSection
          batchXml={null}
          isLoading={false}
          copied={false}
          onLoadXml={() => {}}
          onCopyXml={() => {}}
        />,
      );

      expect(html).toContain("Ver XML del batch");
      expect(html).toContain("priceBatches");
    });

    it("renderiza el contenido XML y el botón 'Copiar XML' cuando el lote se cargó bajo demanda", () => {
      const batchXml: PriceBatchXmlResponse = {
        correlationId: "corr-prices-1",
        fileName: "price-batch-0-0.xml",
        enactorFileName: "price-batch-0-0.xml",
        batchKey: "gs://bucket/prices.dat#chunk0#corr-prices-1#0",
        batchSeq: 0,
        chunkIndex: 0,
        filePath: "gs://bucket/prices.dat",
        skuCount: 2,
        skus: ["1033795447", "1033795455"],
        publishStatus: "PUBLISHED",
        publishedAt: "2026-10-28T17:47:34.410Z",
        xmlContent:
          '<?xml version="1.0" encoding="UTF-8"?><Batch><retail:productPrice><sku>1033795447</sku></retail:productPrice></Batch>',
      };

      const html = renderToStaticMarkup(
        <BatchXmlOnDemandSection
          batchXml={batchXml}
          isLoading={false}
          copied={false}
          onLoadXml={() => {}}
          onCopyXml={() => {}}
        />,
      );

      expect(html).toContain("Copiar XML");
      expect(html).toContain("Recargar XML del batch");
      expect(html).toContain("&lt;Batch&gt;");
      expect(html).toContain("1033795447");
    });
  });

  describe("API URL builders & fetch helpers", () => {
    it("construye paths REST codificados para detalle, xml y skus de un lote", () => {
      expect(buildRunItemDetailPath("corr-1", "price-batch-0-0.xml")).toBe(
        "/runs/corr-1/items/price-batch-0-0.xml",
      );
      expect(buildRunItemBatchXmlPath("corr-1", "price-batch-0-0.xml")).toBe(
        "/runs/corr-1/items/price-batch-0-0.xml/xml",
      );
      expect(buildRunItemSkusPath("corr-1", "price-batch-0-0.xml")).toBe(
        "/runs/corr-1/items/price-batch-0-0.xml/skus",
      );
    });

    it("fetchRunItemDetail, fetchRunItemBatchXml y fetchRunItemSkus invocan los endpoints correctos", async () => {
      const fetchSpy = vi.spyOn(globalThis, "fetch").mockImplementation(async (input) => {
        const url = String(input);
        if (url.endsWith("/xml")) {
          return new Response(
            JSON.stringify({
              correlationId: "corr-1",
              fileName: "price-batch-0-0.xml",
              xmlContent: "<Batch/>",
              skus: ["1033795447"],
            }),
            { status: 200 },
          );
        }
        if (url.endsWith("/skus")) {
          return new Response(
            JSON.stringify([
              { sku: "1033795447", correlationId: "corr-1", active: true, epl: null, eplf: null },
            ]),
            { status: 200 },
          );
        }
        return new Response(
          JSON.stringify({
            fileName: "price-batch-0-0.xml",
            correlationId: "corr-1",
            entity: "prices",
            parsed: null,
            responses: [],
            responseCount: 0,
            status: "PARSED",
            updatedAt: null,
          }),
          { status: 200 },
        );
      });

      const detail = await fetchRunItemDetail("corr-1", "price-batch-0-0.xml");
      expect(detail.fileName).toBe("price-batch-0-0.xml");

      const xml = await fetchRunItemBatchXml("corr-1", "price-batch-0-0.xml");
      expect(xml.xmlContent).toBe("<Batch/>");

      const skus = await fetchRunItemSkus("corr-1", "price-batch-0-0.xml");
      expect(skus).toHaveLength(1);
      expect(skus[0]?.sku).toBe("1033795447");

      expect(fetchSpy).toHaveBeenCalledTimes(3);
    });
  });
});
