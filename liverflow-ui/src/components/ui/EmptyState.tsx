import type { PropsWithChildren, ReactNode } from "react";

interface EmptyStateProps {
  title: string;
  description?: ReactNode;
}

export function EmptyState({
  title,
  description,
  children,
}: PropsWithChildren<EmptyStateProps>) {
  return (
    <div className="flex flex-col items-center gap-3 py-16 text-center">
      <div
        aria-hidden
        className="flex h-14 w-14 items-center justify-center rounded-2xl bg-primary-soft text-primary text-2xl"
      >
        ∅
      </div>
      <h3 className="text-base font-semibold text-foreground">{title}</h3>
      {description && (
        <p className="max-w-md text-sm text-foreground-muted">{description}</p>
      )}
      {children}
    </div>
  );
}
