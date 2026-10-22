/**
 * Clipboard helper diseñado para ser testable sin un browser real.
 *
 * El `writeText` por default usa `navigator.clipboard.writeText` cuando está
 * disponible (todos los browsers evergreen sobre HTTPS o localhost). Los tests
 * inyectan un stub `writerOverride` para no depender de `jsdom`.
 */

export type ClipboardWriter = (text: string) => Promise<void>;

/**
 * Resuelve el writer apropiado en runtime. Devuelve `null` si no hay API
 * disponible (navegador viejo, contexto no-secure, Node sin override).
 */
function defaultWriter(): ClipboardWriter | null {
  const nav =
    typeof globalThis !== "undefined"
      ? (globalThis as unknown as { navigator?: Navigator }).navigator
      : undefined;
  if (nav && nav.clipboard && typeof nav.clipboard.writeText === "function") {
    return (text) => nav.clipboard.writeText(text);
  }
  return null;
}

export async function copyToClipboard(
  text: string,
  writerOverride?: ClipboardWriter | null,
): Promise<void> {
  const writer = writerOverride ?? defaultWriter();
  if (!writer) {
    throw new Error(
      "Clipboard API no disponible. Verifica que la página esté sobre HTTPS o localhost.",
    );
  }
  await writer(text);
}
