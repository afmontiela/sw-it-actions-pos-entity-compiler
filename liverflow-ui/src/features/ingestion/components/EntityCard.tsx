import { clsx } from "clsx";
import { motion } from "framer-motion";
import { Link } from "react-router-dom";
import type { EntityMetadata } from "@/features/ingestion/entityMetadata";

export interface EntityCardProps {
  metadata: EntityMetadata;
  className?: string;
}

/**
 * Composición de clases extraída como función pura para que los tests
 * (vitest env=node) puedan afirmar la shape sin montar React.
 */
export function entityCardClasses(className?: string): string {
  return clsx(
    // `flex h-full flex-col` es crítico: el <Link> renderiza como <a> inline por
    // default; sin esto los hijos no se apilan en columna y el `h-full` del
    // motion.div padre no se propaga, dejando cards de alturas desiguales en la
    // misma row de la grilla.
    "group relative flex h-full flex-col overflow-hidden rounded-2xl",
    "bg-gradient-card-glass border border-glass",
    "p-6 transition-all duration-200",
    "hover:border-glass-strong hover:shadow-lift hover:-translate-y-1",
    "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background",
    className,
  );
}

/**
 * Card de una entidad en `/ingestion`. Click → navega a
 * `/ingestion/{entity.key}`. Usa gradient-card-glass + border-glass para
 * efecto cristal consistente con el tema dark.
 */
export function EntityCard({ metadata, className }: EntityCardProps) {
  return (
    <motion.div
      initial={{ opacity: 0, y: 12 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.3 }}
      className="h-full"
    >
      <Link
        to={`/ingestion/${encodeURIComponent(metadata.key)}`}
        className={entityCardClasses(className)}
        aria-label={`Ingestar ${metadata.humanName}`}
      >
        <div className="flex items-start gap-4">
          <div
            aria-hidden
            className="flex h-14 w-14 shrink-0 items-center justify-center rounded-xl bg-gradient-primary text-foreground-onPrimary text-2xl shadow-neon-sm"
          >
            <span>{metadata.shortIcon}</span>
          </div>
          <div className="min-w-0 flex-1">
            <h3 className="text-lg font-semibold text-foreground">
              {metadata.humanName}
            </h3>
            <p className="mt-1 text-xs font-mono uppercase tracking-wider text-foreground-subtle">
              {metadata.format}
            </p>
          </div>
        </div>
        <p className="mt-4 text-sm text-foreground-muted">
          {metadata.description}
        </p>
        {/* `mt-auto` empuja el CTA al fondo de la card; descripciones de distinta
            longitud dejan de desalinear los chevrones entre cards de una misma row. */}
        <div className="mt-auto flex items-center justify-between pt-6 text-sm font-semibold text-primary-light">
          <span>Ingestar</span>
          <span
            aria-hidden
            className="transition-transform duration-200 group-hover:translate-x-1"
          >
            →
          </span>
        </div>
      </Link>
    </motion.div>
  );
}
