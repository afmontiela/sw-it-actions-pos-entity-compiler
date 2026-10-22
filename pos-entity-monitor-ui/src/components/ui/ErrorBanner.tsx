import { motion } from "framer-motion";
import { clsx } from "clsx";
import type { PropsWithChildren } from "react";
import { fadeIn } from "@/theme/motion";

interface ErrorBannerProps {
  kind?: "danger" | "warning";
  title?: string;
  message: string;
  onDismiss?: () => void;
  className?: string;
}

const kindClasses = {
  danger:
    "border-status-danger/30 bg-status-danger/8 text-status-danger",
  warning:
    "border-status-warning/35 bg-status-warning/10 text-status-warning",
};

export function ErrorBanner({
  kind = "danger",
  title,
  message,
  onDismiss,
  className,
  children,
}: PropsWithChildren<ErrorBannerProps>) {
  return (
    <motion.div
      variants={fadeIn}
      initial="hidden"
      animate="visible"
      role="alert"
      className={clsx(
        "flex items-start gap-3 rounded-xl border px-4 py-3",
        kindClasses[kind],
        className,
      )}
    >
      <div className="flex-1 text-sm">
        {title && <div className="font-semibold">{title}</div>}
        <div className="text-foreground">{message}</div>
        {children}
      </div>
      {onDismiss && (
        <button
          type="button"
          onClick={onDismiss}
          aria-label="Cerrar"
          className="text-foreground-subtle hover:text-foreground"
        >
          ×
        </button>
      )}
    </motion.div>
  );
}
