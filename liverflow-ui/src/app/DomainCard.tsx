import { Link } from "react-router-dom";
import type { DomainSummaryDto } from "@/api/types";

export interface DomainCardProps {
  domain: Pick<DomainSummaryDto, "id" | "name" | "description">;
}

/**
 * Card hero clicable de un dominio de comercio unificado en el dashboard principal (`/`).
 * Al hacer clic navega a la página específica del dominio (`/domains/:domainId`).
 */
export function DomainCard({ domain }: DomainCardProps) {
  return (
    <Link
      to={`/domains/${domain.id}`}
      data-testid={`domain-card-${domain.id}`}
      aria-label={domain.name}
      className="group block h-full rounded-3xl border border-glass bg-gradient-card-glass p-8 shadow-card transition-all duration-200 hover:-translate-y-2 hover:border-glass-strong hover:shadow-hero focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background"
    >
      <div
        aria-hidden
        className="mb-6 flex h-20 w-20 items-center justify-center rounded-2xl bg-gradient-primary text-4xl text-foreground-onPrimary shadow-lift"
      >
        <span>🏬</span>
      </div>
      <p className="font-mono text-xs uppercase tracking-wider text-foreground-subtle">
        {domain.id}
      </p>
      <h2 className="mt-1 text-2xl font-bold tracking-tight text-foreground">
        {domain.name}
      </h2>
      <p className="mt-4 text-base text-foreground-muted">
        {domain.description}
      </p>
      <div className="mt-8 inline-flex items-center gap-2 text-sm font-semibold text-primary-light">
        <span>Abrir dominio</span>
        <span
          aria-hidden
          className="transition-transform duration-200 group-hover:translate-x-1"
        >
          →
        </span>
      </div>
    </Link>
  );
}
