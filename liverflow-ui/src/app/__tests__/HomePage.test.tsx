import { renderToStaticMarkup } from "react-dom/server";
import { MemoryRouter, Route, Routes } from "react-router-dom";
import { describe, expect, it } from "vitest";
import type { DomainSummaryDto } from "@/api/types";
import { DomainCard } from "@/app/DomainCard";
import {
  DOMAIN_SECTION_CARDS,
  DomainDetailPage,
  findDomainById,
} from "@/app/DomainDetailPage";
import {
  DEFAULT_DOMAINS,
  HomePage,
  resolveDashboardDomains,
} from "@/app/HomePage";

const serviciosRetailDomain: DomainSummaryDto = DEFAULT_DOMAINS[0]!;

describe("HomePage domain dashboard & DomainDetailPage", () => {
  describe("resolveDashboardDomains", () => {
    it("returns DEFAULT_DOMAINS with 'Servicios Retail' when data is undefined or empty", () => {
      expect(resolveDashboardDomains()).toEqual(DEFAULT_DOMAINS);
      expect(resolveDashboardDomains([])).toEqual(DEFAULT_DOMAINS);
      expect(DEFAULT_DOMAINS[0]?.id).toBe("servicios-retail");
      expect(DEFAULT_DOMAINS[0]?.name).toBe("Servicios Retail");
      expect(DEFAULT_DOMAINS[0]?.description).toContain("entity-compiler");
    });

    it("returns provided domains list when populated (including multi-domain catalogs)", () => {
      const tendersDomain: DomainSummaryDto = {
        id: "tenders",
        name: "Tenders",
        description: "Procesamiento de medios de pago y promociones.",
        entities: ["tender"],
        endpoints: ["tenders-gateway"],
        counters: { inProgress: 0, completed: 0, failed: 0, total: 0 },
      };

      const resolved = resolveDashboardDomains([
        serviciosRetailDomain,
        tendersDomain,
      ]);
      expect(resolved).toHaveLength(2);
      expect(resolved.map((d) => d.id)).toEqual(["servicios-retail", "tenders"]);
    });
  });

  describe("DomainCard & HomePage rendering (/)", () => {
    it("renders clickable 'Servicios Retail' card linking to /domains/servicios-retail without counters or health badge", () => {
      const html = renderToStaticMarkup(
        <MemoryRouter>
          <HomePage />
        </MemoryRouter>,
      );

      expect(html).toContain("Dashboard de dominios");
      expect(html).toContain("Servicios Retail");
      expect(html).toContain("servicios-retail");
      expect(html).toContain("entity-compiler");
      expect(html).toContain("Abrir dominio");
      expect(html).toContain('href="/domains/servicios-retail"');
      expect(html).toContain('data-testid="domain-card-servicios-retail"');

      // Confirm counters and health badges are NOT shown on the card
      expect(html).not.toContain("En curso");
      expect(html).not.toContain("Con error");
      expect(html).not.toContain("Salud:");
    });

    it("renders DomainCard directly with link to /domains/:id", () => {
      const html = renderToStaticMarkup(
        <MemoryRouter>
          <DomainCard domain={serviciosRetailDomain} />
        </MemoryRouter>,
      );

      expect(html).toContain('href="/domains/servicios-retail"');
      expect(html).toContain("Servicios Retail");
    });
  });

  describe("DomainDetailPage (/domains/:domainId)", () => {
    it("findDomainById resolves 'servicios-retail' and returns undefined for unknown IDs", () => {
      expect(findDomainById("servicios-retail")?.name).toBe("Servicios Retail");
      expect(findDomainById("unknown-domain")).toBeUndefined();
      expect(findDomainById(undefined)).toBeUndefined();
    });

    it("renders the 2 operational cards ('Ingesta Manual' -> /ingestion and 'Monitoreo' -> /monitoring) for /domains/servicios-retail", () => {
      const html = renderToStaticMarkup(
        <MemoryRouter initialEntries={["/domains/servicios-retail"]}>
          <Routes>
            <Route path="/domains/:domainId" element={<DomainDetailPage />} />
          </Routes>
        </MemoryRouter>,
      );

      expect(html).toContain('data-testid="domain-detail-servicios-retail"');
      expect(html).toContain("Servicios Retail");
      expect(html).toContain("Volver a dominios");
      expect(html).toContain('href="/"');

      expect(DOMAIN_SECTION_CARDS).toHaveLength(2);
      expect(html).toContain("Ingesta Manual");
      expect(html).toContain('href="/ingestion"');
      expect(html).toContain("Monitoreo");
      expect(html).toContain('href="/monitoring"');
    });

    it("renders NotFound when navigating to an unknown domain ID", () => {
      const html = renderToStaticMarkup(
        <MemoryRouter initialEntries={["/domains/inexistente"]}>
          <Routes>
            <Route path="/domains/:domainId" element={<DomainDetailPage />} />
          </Routes>
        </MemoryRouter>,
      );

      expect(html).toContain("404");
      expect(html).not.toContain("data-testid=\"domain-detail-");
    });
  });
});
