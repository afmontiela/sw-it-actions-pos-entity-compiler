import { motion } from "framer-motion";
import type { DomainSummaryDto } from "@/api/types";
import { DomainCard } from "./DomainCard";

/**
 * Catálogo declarativo de dominios de comercio unificado mostrados en el dashboard
 * principal (`/`). Añadir un nuevo dominio (p.ej. `"Tenders"`) consiste en agregar
 * una entrada a este arreglo sin cambios estructurales en la UI.
 */
export const DEFAULT_DOMAINS: DomainSummaryDto[] = [
  {
    id: "servicios-retail",
    name: "Servicios Retail",
    description:
      "Microservicios de compilación e ingesta de entidades POS hacia Enactor (entity-compiler).",
    entities: [
      "exrates",
      "exchangerate",
      "prices",
      "productPrice",
      "user",
      "store",
      "commercialhierarchy",
      "letters",
      "employee",
      "subbrand",
    ],
    endpoints: ["estate-manager"],
    counters: {
      inProgress: 0,
      completed: 0,
      failed: 0,
      total: 0,
    },
  },
];

export function resolveDashboardDomains(
  data?: DomainSummaryDto[],
): DomainSummaryDto[] {
  if (data && data.length > 0) {
    return data;
  }
  return DEFAULT_DOMAINS;
}

export function HomePage() {
  const domains = resolveDashboardDomains();

  return (
    <div className="mx-auto max-w-6xl">
      <motion.header
        initial={{ opacity: 0, y: -12 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.4 }}
        className="mb-10 text-center"
      >
        <p className="text-xs font-semibold uppercase tracking-widest text-primary-light">
          LiverFlow
        </p>
        <h1 className="mt-2 text-4xl font-bold tracking-tight text-foreground sm:text-5xl">
          Dashboard de dominios
        </h1>
        <p className="mx-auto mt-4 max-w-2xl text-base text-foreground-muted">
          Selecciona un dominio de comercio unificado para acceder a su ingesta
          manual y monitoreo en tiempo real.
        </p>
      </motion.header>

      <div
        className={
          domains.length === 1
            ? "mx-auto max-w-2xl"
            : "grid grid-cols-1 gap-6 md:grid-cols-2"
        }
      >
        {domains.map((domain, idx) => (
          <motion.div
            key={domain.id}
            initial={{ opacity: 0, y: 20 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.4, delay: 0.1 + idx * 0.08 }}
          >
            <DomainCard domain={domain} />
          </motion.div>
        ))}
      </div>
    </div>
  );
}
