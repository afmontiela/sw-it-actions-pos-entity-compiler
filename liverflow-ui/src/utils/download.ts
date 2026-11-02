/**
 * Download helper diseñado para ser testable sin un browser real.
 *
 * El patrón es el clásico "anchor + object URL": crea un `Blob`, genera un
 * object URL, dispara click sobre un `<a download="...">` oculto, y revoca el
 * URL. Los tests inyectan `envOverride` para evitar depender de `jsdom`.
 */

export interface DownloadEnvironment {
  createObjectUrl: (blob: Blob) => string;
  revokeObjectUrl: (url: string) => void;
  createAnchor: () => DownloadAnchor;
}

/** Minimal subset del `HTMLAnchorElement` que necesitamos para el download. */
export interface DownloadAnchor {
  href: string;
  download: string;
  rel: string;
  style: { display: string };
  click: () => void;
  remove: () => void;
}

/**
 * Resuelve el environment por default. Si estamos en un browser con `document`
 * y `URL`, retorna la implementación real; si no, retorna `null` (los tests
 * deben pasar un override o la función lanzará).
 */
function defaultEnvironment(): DownloadEnvironment | null {
  const g = globalThis as unknown as {
    document?: Document;
    URL?: { createObjectURL: (b: Blob) => string; revokeObjectURL: (u: string) => void };
  };
  if (!g.document || !g.URL) return null;
  const doc = g.document;
  const url = g.URL;
  return {
    createObjectUrl: (blob) => url.createObjectURL(blob),
    revokeObjectUrl: (u) => url.revokeObjectURL(u),
    createAnchor: () => {
      const a = doc.createElement("a");
      a.style.display = "none";
      doc.body.appendChild(a);
      return a as unknown as DownloadAnchor;
    },
  };
}

export function downloadBlob(
  content: string,
  fileName: string,
  mimeType: string,
  envOverride?: DownloadEnvironment | null,
): void {
  const env = envOverride ?? defaultEnvironment();
  if (!env) {
    throw new Error(
      "Download API no disponible (no estamos en un browser con document + URL).",
    );
  }
  const blob = new Blob([content], { type: mimeType });
  const objectUrl = env.createObjectUrl(blob);
  const anchor = env.createAnchor();
  anchor.href = objectUrl;
  anchor.download = fileName;
  anchor.rel = "noopener";
  anchor.click();
  anchor.remove();
  env.revokeObjectUrl(objectUrl);
}
