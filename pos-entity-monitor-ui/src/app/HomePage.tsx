import { motion } from "framer-motion";
import { Link } from "react-router-dom";

/**
 * Home / landing root. Dos cards hero side-by-side:
 *   - "Ingesta Manual" → /ingestion
 *   - "Monitoreo"      → /monitoring
 *
 * Visualmente usa `bg-gradient-card-glass` + border-glass con hero shadow
 * tintado del gradient que representa a cada sección. La card de monitoreo
 * usa gradient-primary (burgundy) y la de ingesta usa gradient-accent-orange
 * para diferenciarlas sin ambigüedad.
 */

type HeroCard = {
  to: string;
  title: string;
  tagline: string;
  description: string;
  ctaLabel: string;
  shortIcon: string;
  gradient: "primary" | "accent";
};

const CARDS: HeroCard[] = [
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
    tagline: "pos-entity-monitor",
    description:
      "Trazabilidad end-to-end del pipeline en vivo: runs, items, eventos Pub/Sub y salud de endpoints externos.",
    ctaLabel: "Abrir dashboard",
    shortIcon: "📊",
    gradient: "primary",
  },
];

export function HomePage() {
  return (
    <div className="mx-auto max-w-6xl">
      <motion.header
        initial={{ opacity: 0, y: -12 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.4 }}
        className="mb-10 text-center"
      >
        <p className="text-xs font-semibold uppercase tracking-widest text-primary-light">
          POS Entity
        </p>
        <h1 className="mt-2 text-4xl font-bold tracking-tight text-foreground sm:text-5xl">
          Centro de operaciones
        </h1>
        <p className="mx-auto mt-4 max-w-2xl text-base text-foreground-muted">
          Elige una sección para empezar. La ingesta manual opera contra el
          compilador; el monitoreo observa el pipeline distribuido.
        </p>
      </motion.header>

      <div className="grid grid-cols-1 gap-6 md:grid-cols-2">
        {CARDS.map((card, idx) => (
          <motion.div
            key={card.to}
            initial={{ opacity: 0, y: 20 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.4, delay: 0.1 + idx * 0.08 }}
          >
            <Link
              to={card.to}
              className="group block h-full rounded-3xl bg-gradient-card-glass border border-glass p-8 transition-all duration-200 hover:border-glass-strong hover:-translate-y-2 hover:shadow-hero focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background"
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
              <p className="text-xs font-mono uppercase tracking-wider text-foreground-subtle">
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
