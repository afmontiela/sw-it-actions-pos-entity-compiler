import { clsx } from "clsx";
import type { ButtonHTMLAttributes, PropsWithChildren } from "react";

type Variant = "primary" | "secondary" | "ghost" | "danger";
type Size = "sm" | "md";

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: Variant;
  size?: Size;
}

const base =
  "inline-flex items-center justify-center gap-2 rounded-xl font-semibold transition-all duration-200 " +
  "focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background " +
  "disabled:cursor-not-allowed disabled:opacity-50";

const variants: Record<Variant, string> = {
  // Primary = CTA solid violeta con lift sombra suave en hover.
  primary:
    "bg-gradient-primary text-foreground-onPrimary shadow-lift " +
    "hover:brightness-105 hover:-translate-y-0.5 " +
    "active:translate-y-0 active:brightness-95",
  // Secondary = acción destacada pero no la principal (violeta soft).
  secondary:
    "bg-primary-soft text-primary border border-primary/20 " +
    "hover:bg-primary/15 hover:border-primary/40",
  // Ghost = terciaria (texto + hover muy sutil).
  ghost:
    "bg-transparent text-foreground-muted border border-border-contrast " +
    "hover:border-primary/40 hover:text-primary hover:bg-primary-soft",
  danger:
    "bg-status-danger/10 text-status-danger border border-status-danger/30 " +
    "hover:bg-status-danger/20 hover:border-status-danger/60",
};

const sizes: Record<Size, string> = {
  sm: "h-8 px-3 text-sm",
  md: "h-10 px-4 text-sm",
};

export function Button({
  variant = "primary",
  size = "md",
  className,
  children,
  ...rest
}: PropsWithChildren<ButtonProps>) {
  return (
    <button
      {...rest}
      className={clsx(base, variants[variant], sizes[size], className)}
    >
      {children}
    </button>
  );
}
