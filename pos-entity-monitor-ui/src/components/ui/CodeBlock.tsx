import { clsx } from "clsx";

export type CodeBlockLanguage = "json" | "xml" | "text";

export interface CodeBlockProps {
  content: string;
  language: CodeBlockLanguage;
  className?: string;
  /**
   * Si `true`, el `<pre>` NO envuelve lineas y permite scroll horizontal
   * (default). Si `false`, se habilita `whitespace-pre-wrap` para no cortar.
   */
  noWrap?: boolean;
}

/**
 * Composición de clases del `CodeBlock` extraída como función pura para que
 * los tests (vitest env=node) puedan afirmar la shape sin montar React.
 * NO uses `text-white`/`#...` literales — todo pasa por tokens Tailwind del
 * tema "friendly dashboard" (ver AGENTS.md).
 */
export function codeBlockClasses(language: CodeBlockLanguage, noWrap: boolean): string {
  return clsx(
    // Base layout
    "font-mono text-xs leading-relaxed",
    "rounded-xl",
    "p-4",
    // Theming (friendly dashboard)
    "bg-background-sunken",
    "text-foreground",
    "border border-border-contrast-soft",
    // Scroll vs wrap
    noWrap ? "overflow-x-auto whitespace-pre" : "whitespace-pre-wrap break-words",
    // Idioma — hoy sin syntax highlighting; el data-attr habilita futuros
    // addons de highlighting sin renombrar.
    `code-block-${language}`,
  );
}

/**
 * Code viewer barebones. No añade syntax highlighting (fuera de scope) — se
 * limita a renderizar el contenido ya pretty-printed por {@link
 * import("@/utils/prettyPrint").prettyPrintForStage} con tipografía monospace,
 * fondo `bg-background-sunken` del tema violet-light, y scroll horizontal.
 */
export function CodeBlock({ content, language, className, noWrap = true }: CodeBlockProps) {
  return (
    <pre
      data-language={language}
      className={clsx(codeBlockClasses(language, noWrap), className)}
    >
      <code>{content}</code>
    </pre>
  );
}
