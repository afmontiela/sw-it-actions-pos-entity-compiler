import { clsx } from "clsx";
import type { HTMLAttributes, PropsWithChildren } from "react";

interface CardProps extends HTMLAttributes<HTMLDivElement> {
  variant?: "default" | "glass" | "accent" | "hero" | "heroPink";
  interactive?: boolean;
}

/**
 * Variantes:
 * - `default`: card blanca con sombra suave + rounded-2xl. Uso general.
 * - `glass`: card blanca con backdrop-blur — para hero containers.
 * - `accent`: card blanca con borde violeta prominente + lift shadow.
 * - `hero`: card con gradiente violeta sólido + texto blanco + hero shadow.
 * - `heroPink`: card con gradiente coral + texto blanco + hero-pink shadow.
 *   Uso: UN solo card de énfasis máximo por pantalla (como "My Jogging"
 *   del dashboard de referencia).
 */
export function Card({
  variant = "default",
  interactive = false,
  className,
  children,
  ...rest
}: PropsWithChildren<CardProps>) {
  return (
    <div
      {...rest}
      className={clsx(
        "relative overflow-hidden rounded-2xl transition-all duration-200",
        // DEFAULT: card blanca con sombra suave + border MUY tenue (sin
        // "borde negro apagado"). Shadow hace el trabajo de separación.
        variant === "default" &&
          "bg-background-raised shadow-card",
        // GLASS: card blanca con backdrop-blur, ideal para contenedores secundarios.
        variant === "glass" &&
          "bg-background-raised/70 backdrop-blur-xl shadow-card",
        // ACCENT: card blanca con border violeta prominente + lift shadow —
        // llama la atención sin saturar.
        variant === "accent" &&
          "bg-background-raised shadow-lift border-2 border-primary/40",
        // HERO: gradiente violeta sólido — para el card principal de la vista.
        variant === "hero" &&
          "bg-gradient-primary text-foreground-onPrimary shadow-hero",
        // HERO PINK: gradiente coral/rosa — para el card accent de énfasis máximo.
        variant === "heroPink" &&
          "bg-gradient-accent-pink text-foreground-onPrimary shadow-hero-pink",
        interactive &&
          "cursor-pointer hover:-translate-y-0.5 hover:shadow-lift",
        className,
      )}
    >
      {children}
    </div>
  );
}

export function CardHeader({
  className,
  children,
  ...rest
}: PropsWithChildren<HTMLAttributes<HTMLDivElement>>) {
  return (
    <div
      {...rest}
      className={clsx(
        "flex items-center justify-between gap-4 border-b border-border-contrast-soft px-6 py-5",
        className,
      )}
    >
      {children}
    </div>
  );
}

/**
 * Pequeña barra violeta a la izquierda del título — marca visualmente el
 * header del card sin agregar peso. Útil cuando varios cards están en una
 * misma vista y queremos diferenciar su "importancia".
 */
export function CardAccentBar({ className }: { className?: string }) {
  return (
    <span
      aria-hidden
      className={clsx(
        "inline-block h-6 w-1 shrink-0 rounded-full bg-gradient-primary",
        className,
      )}
    />
  );
}

export function CardBody({
  className,
  children,
  ...rest
}: PropsWithChildren<HTMLAttributes<HTMLDivElement>>) {
  return (
    <div {...rest} className={clsx("px-6 py-5", className)}>
      {children}
    </div>
  );
}

export function CardTitle({
  className,
  children,
  ...rest
}: PropsWithChildren<HTMLAttributes<HTMLHeadingElement>>) {
  return (
    <h2
      {...rest}
      className={clsx(
        "text-base font-semibold tracking-tight",
        className,
      )}
    >
      {children}
    </h2>
  );
}
