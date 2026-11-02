import { clsx } from "clsx";
import type { KeyboardEvent } from "react";
import { useCallback, useRef } from "react";

export type IngestionTabId = "file" | "form";

export interface IngestionTab {
  id: IngestionTabId;
  label: string;
  icon: React.ReactNode;
  /** Si está `true`, el tab se muestra deshabilitado (ej: entidad sin schema). */
  disabled?: boolean;
  /** Hint que aparece en el `title` del tab cuando está deshabilitado. */
  disabledHint?: string;
}

export interface IngestionTabsProps {
  tabs: IngestionTab[];
  activeTab: IngestionTabId;
  onTabChange: (tab: IngestionTabId) => void;
  className?: string;
}

/**
 * Composición de clases del tab button. Pura para unit test — los tests
 * verifican que `active` cambie entre estilo primario y neutral.
 */
export function tabButtonClasses(active: boolean, disabled: boolean): string {
  return clsx(
    "relative flex items-center gap-2 px-4 py-2.5 text-sm font-semibold transition-all duration-200",
    "border-b-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary focus-visible:ring-offset-2 focus-visible:ring-offset-background rounded-t-lg",
    active
      ? "border-primary text-primary-light"
      : "border-transparent text-foreground-muted hover:text-foreground hover:border-border-contrast",
    disabled && "opacity-40 cursor-not-allowed hover:text-foreground-muted hover:border-transparent",
  );
}

/**
 * Tablist accesible (ARIA pattern). 2 tabs:
 *   - "Subir archivo" (default) — mantiene el flujo file-drop existente.
 *   - "Escribir manualmente" — ingesta via `ManualEntryGrid`.
 *
 * Navegación por teclado: `←`/`→` cicla entre tabs habilitados, `Home`/`End`
 * salta al primero/último. `Enter`/`Space` activa el tab enfocado (ya lo hace
 * `<button>` nativo). Tab normal sale del tablist al panel.
 */
export function IngestionTabs({
  tabs,
  activeTab,
  onTabChange,
  className,
}: IngestionTabsProps) {
  const refs = useRef<Array<HTMLButtonElement | null>>([]);

  const enabledIndices = tabs
    .map((t, i) => (t.disabled ? -1 : i))
    .filter((i) => i >= 0);
  const activeIndex = tabs.findIndex((t) => t.id === activeTab);

  const handleKeyDown = useCallback(
    (ev: KeyboardEvent<HTMLDivElement>) => {
      if (enabledIndices.length === 0) return;
      const currentPos = enabledIndices.indexOf(activeIndex);
      let nextIndex: number | null = null;

      switch (ev.key) {
        case "ArrowRight": {
          const nextPos = (currentPos + 1) % enabledIndices.length;
          nextIndex = enabledIndices[nextPos];
          break;
        }
        case "ArrowLeft": {
          const prevPos =
            currentPos <= 0 ? enabledIndices.length - 1 : currentPos - 1;
          nextIndex = enabledIndices[prevPos];
          break;
        }
        case "Home":
          nextIndex = enabledIndices[0];
          break;
        case "End":
          nextIndex = enabledIndices[enabledIndices.length - 1];
          break;
      }

      if (nextIndex !== null) {
        ev.preventDefault();
        const nextTab = tabs[nextIndex];
        onTabChange(nextTab.id);
        refs.current[nextIndex]?.focus();
      }
    },
    [enabledIndices, activeIndex, tabs, onTabChange],
  );

  return (
    <div
      role="tablist"
      aria-label="Modo de ingesta"
      onKeyDown={handleKeyDown}
      className={clsx(
        "flex items-center gap-1 border-b border-border-contrast",
        className,
      )}
    >
      {tabs.map((tab, i) => {
        const isActive = tab.id === activeTab;
        return (
          <button
            key={tab.id}
            ref={(el) => {
              refs.current[i] = el;
            }}
            role="tab"
            type="button"
            id={`ingestion-tab-${tab.id}`}
            aria-selected={isActive}
            aria-controls={`ingestion-panel-${tab.id}`}
            // Solo el tab activo participa del tab order; el resto se alcanza
            // con las flechas del tablist (pattern WAI-ARIA Authoring Practices).
            tabIndex={isActive ? 0 : -1}
            disabled={tab.disabled}
            title={tab.disabled ? tab.disabledHint : undefined}
            onClick={() => !tab.disabled && onTabChange(tab.id)}
            className={tabButtonClasses(isActive, Boolean(tab.disabled))}
          >
            <span aria-hidden className="text-base">
              {tab.icon}
            </span>
            {tab.label}
          </button>
        );
      })}
    </div>
  );
}
