import { useDispatch, useSelector } from "react-redux";
import { AnimatePresence, motion } from "framer-motion";
import { clsx } from "clsx";
import { useEffect } from "react";
import type { AppDispatch } from "@/app/store";
import {
  dismissToast,
  selectToasts,
  type ToastKind,
} from "@/features/toast/toastSlice";
import { getRetryHandler } from "@/features/toast/retryRegistry";
import { Button } from "./Button";

const kindClasses: Record<ToastKind, string> = {
  info: "border-status-info/30 bg-background-raised",
  success: "border-status-success/30 bg-background-raised",
  warning: "border-status-warning/30 bg-background-raised",
  error: "border-status-danger/30 bg-background-raised",
};

const dotClasses: Record<ToastKind, string> = {
  info: "bg-status-info",
  success: "bg-status-success",
  warning: "bg-status-warning",
  error: "bg-status-danger",
};

interface AutoDismissProps {
  toastId: string;
  autoDismissMs: number;
}

function AutoDismiss({ toastId, autoDismissMs }: AutoDismissProps) {
  const dispatch = useDispatch<AppDispatch>();
  useEffect(() => {
    if (!autoDismissMs) return;
    const timer = window.setTimeout(() => {
      dispatch(dismissToast(toastId));
    }, autoDismissMs);
    return () => window.clearTimeout(timer);
  }, [autoDismissMs, toastId, dispatch]);
  return null;
}

export function ToastHost() {
  const toasts = useSelector(selectToasts);
  const dispatch = useDispatch<AppDispatch>();

  return (
    <div
      className="pointer-events-none fixed bottom-6 right-6 z-50 flex w-full max-w-sm flex-col gap-3"
      role="region"
      aria-label="Notificaciones"
    >
      <AnimatePresence initial={false}>
        {toasts.map((t) => (
          <motion.div
            key={t.id}
            layout
            initial={{ opacity: 0, y: 24, scale: 0.96 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: 12, scale: 0.96 }}
            transition={{ duration: 0.2 }}
            className={clsx(
              "pointer-events-auto rounded-xl border px-4 py-3 shadow-lift",
              kindClasses[t.kind],
            )}
          >
            <AutoDismiss toastId={t.id} autoDismissMs={t.autoDismissMs ?? 0} />
            <div className="flex items-start gap-3">
              <span
                aria-hidden
                className={clsx(
                  "mt-1.5 inline-block h-2 w-2 shrink-0 rounded-full",
                  dotClasses[t.kind],
                )}
              />
              <div className="flex-1 text-sm text-foreground">{t.message}</div>
              <button
                type="button"
                onClick={() => dispatch(dismissToast(t.id))}
                className="text-foreground-subtle hover:text-foreground"
                aria-label="Cerrar notificación"
              >
                ×
              </button>
            </div>
            {t.actionLabel && t.actionId && (
              <div className="mt-2 flex justify-end">
                <Button
                  size="sm"
                  variant="ghost"
                  onClick={() => {
                    const handler = getRetryHandler(t.actionId as string);
                    if (handler) handler();
                    dispatch(dismissToast(t.id));
                  }}
                >
                  {t.actionLabel}
                </Button>
              </div>
            )}
          </motion.div>
        ))}
      </AnimatePresence>
    </div>
  );
}
