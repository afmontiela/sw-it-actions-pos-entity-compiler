import { useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { clsx } from "clsx";

/**
 * Nota corta al pasar el cursor. Se pinta en un portal para que el recorte
 * del diagrama no la esconda.
 */
export function HoverTip({
  text,
  className,
  children,
}: {
  text?: string;
  className?: string;
  children: ReactNode;
}) {
  const [pos, setPos] = useState<{ x: number; y: number } | null>(null);
  if (!text) {
    return <div className={className}>{children}</div>;
  }

  const place = (event: { clientX: number; clientY: number }) => {
    const width = 272;
    const left = Math.min(event.clientX + 14, window.innerWidth - width - 8);
    const top = Math.min(event.clientY + 18, window.innerHeight - 96);
    setPos({ x: Math.max(8, left), y: Math.max(8, top) });
  };

  return (
    <div
      className={clsx("pointer-events-auto cursor-help", className)}
      onMouseEnter={place}
      onMouseMove={place}
      onMouseLeave={() => setPos(null)}
    >
      {children}
      {pos &&
        createPortal(
          <div
            role="tooltip"
            className="pointer-events-none fixed z-[80] w-64 rounded-xl border-glass bg-background-raised px-3 py-2 text-xs leading-relaxed text-foreground shadow-soft"
            style={{ left: pos.x, top: pos.y }}
          >
            {text}
          </div>,
          document.body,
        )}
    </div>
  );
}

export function HelpMark() {
  return (
    <span
      aria-hidden
      className="inline-flex h-4 w-4 shrink-0 items-center justify-center rounded-full border border-border-contrast text-[10px] font-bold text-foreground-subtle"
    >
      ?
    </span>
  );
}
