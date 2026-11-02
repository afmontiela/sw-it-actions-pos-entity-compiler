import { motion } from "framer-motion";
import { Link, useParams } from "react-router-dom";
import type { DomainSummaryDto } from "@/api/types";
import { DEFAULT_DOMAINS } from "@/app/HomePage";
import { NotFound } from "@/components/layout/NotFound";

export type DomainHeroCard = {
  to: string;
  title: string;
  tagline: string;
  description: string;
  ctaLabel: string;
  shortIcon: string;
  gradient: "primary" | "accent";
};

export const DOMAIN_SECTION_CARDS: DomainHeroCard[] = [
  {
    to: "/ingestion",
    title: "Ingesta Manual",
    tagline: "entity-compiler",
    description:
      "Carga manual de archivos CSV / DAT al compilador. Convierte a XML y, opcionalmente, lo envía al Estate Manager.",
    ctaLabel: "Ingestar un archivo",
    shortIcon: "📤",
    gradient: "accent",
  },
  {
    to: "/monitoring",
    title: "Monitoreo",
    tagline: "liverflow-backend",
    description:
      "Trazabilidad end-to-end del pipeline en vivo: runs, items, eventos Pub/Sub y salud de endpoints externos.",
    ctaLabel: "Abrir dashboard",
    shortIcon: "📊",
    gradient: "primary",
  },
];

export function findDomainById(
  domainId: string | undefined,
  domains: DomainSummaryDto[] = DEFAULT_DOMAINS,
): DomainSummaryDto | undefined {
  if (!domainId) return undefined;
  return domains.find((d) => d.id === domainId);
}

/**
 * Vista específica de un dominio (`/domains/:domainId`, p.ej. `/domains/servicios-retail`).
 * Presenta las cards operativas del dominio ("Ingesta Manual" → `/ingestion` y
 * "Monitoreo" → `/monitoring`).
 */
export function DomainDetailPage() {
  const { domainId } = useParams<{ domainId: string }>();
  const domain = findDomainById(domainId);

  if (!domain) {
    return <NotFound />;
  }

  return <DomainDetailView domain={domain} />;
}

export function DomainDetailView({
  domain,
}: {
  domain: Pick<DomainSummaryDto, "id" | "name" | "description">;
}) {
  return (
    <div className="mx-auto max-w-6xl" data-testid={`domain-detail-${domain.id}`}>
      <div className="mb-6">
        <Link
          to="/"
          className="inline-flex items-center gap-2 text-sm font-medium text-foreground-muted transition-colors hover:text-foreground"
        >
          <span aria-hidden>←</span>
          <span>Volver a dominios</span>
        </Link>
      </div>

      <motion.header
        initial={{ opacity: 0, y: -12 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.4 }}
        className="mb-10 text-center"
      >
        <p className="font-mono text-xs font-semibold uppercase tracking-widest text-primary-light">
          {domain.id}
        </p>
        <h1 className="mt-2 text-4xl font-bold tracking-tight text-foreground sm:text-5xl">
          {domain.name}
        </h1>
        <p className="mx-auto mt-4 max-w-2xl text-base text-foreground-muted">
          {domain.description}
        </p>
      </motion.header>

      <div className="grid grid-cols-1 gap-6 md:grid-cols-2">
        {DOMAIN_SECTION_CARDS.map((card, idx) => (
          <motion.div
            key={card.to}
            initial={{ opacity: 0, y: 20 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.4, delay: 0.1 + idx * 0.08 }}
          >
            <Link
              to={card.to}
              className="group block h-full rounded-3xl border border-glass bg-gradient-card-glass p-8 transition-all duration-200 hover:-translate-y-2 hover:border-glass-strong hover:shadow-hero focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background"
              aria-label={card.title}
            >
              <div
                aria-hidden
                className={
                  "mb-6 flex h-20 w-20 items-center justify-center rounded-2xl text-4xl text-foreground-onPrimary shadow-lift " +
                  (card.gradient === "primary"
                    ? "bg-gradient-primary"
                    : "bg-gradient-accent-orange")
                }
              >
                <span>{card.shortIcon}</span>
              </div>
              <p className="font-mono text-xs uppercase tracking-wider text-foreground-subtle">
                {card.tagline}
              </p>
              <h2 className="mt-1 text-2xl font-bold tracking-tight text-foreground">
                {card.title}
              </h2>
              <p className="mt-4 text-base text-foreground-muted">
                {card.description}
              </p>
              <div
                className={
                  "mt-8 inline-flex items-center gap-2 text-sm font-semibold " +
                  (card.gradient === "primary"
                    ? "text-primary-light"
                    : "text-accent-orange")
                }
              >
                <span>{card.ctaLabel}</span>
                <span
                  aria-hidden
                  className="transition-transform duration-200 group-hover:translate-x-1"
                >
                  →
                </span>
              </div>
            </Link>
          </motion.div>
        ))}
      </div>
    </div>
  );
}
