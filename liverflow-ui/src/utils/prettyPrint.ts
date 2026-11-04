/**
 * Pretty-printers deliberadamente simples y defensivos para los payloads crudos
 * que el backend sirve en `GET /api/pipeline/events/{eventId}`.
 *
 * Reglas comunes a los 3 helpers:
 *   - NUNCA lanzan: cualquier error de parsing devuelve el input verbatim.
 *   - El fallback `0x<hex>` (que `PubSubIncomingMessage.payloadAsUtf8()` produce
 *     para payloads no-UTF-8) se devuelve verbatim en todos los casos (ni JSON
 *     ni XML lo entiende).
 *   - El input `null`/`undefined`/`""` se devuelve como string vacío.
 */

export function prettyPrintJson(raw: string | null | undefined): string {
  if (!raw) return "";
  try {
    const parsed = JSON.parse(raw);
    return JSON.stringify(parsed, null, 2);
  } catch {
    return raw;
  }
}

/**
 * Pretty-printer de XML sin dependencias externas (no browser DOM, no librerías
 * grandes). Tokeniza por `<...>` y aplica indent de 2 espacios según el nivel.
 *
 * Soporta:
 *   - Declaración `<?xml ...?>` como primer token (no cuenta como open).
 *   - Elementos self-closing `<tag />` (no cambian depth).
 *   - Elementos con texto inline `<tag>value</tag>` (no se parten).
 *   - CDATA `<![CDATA[...]]>` (se preserva literalmente).
 *   - Comentarios `<!-- ... -->` (se preservan literalmente).
 *
 * NO soporta:
 *   - Validación de well-formedness (de-propósito; nunca lanza).
 *   - Namespaces complejos o DTDs embebidos.
 *
 * Para XML malformado o muy raro, devuelve el input verbatim en vez de romper
 * la pantalla.
 */
export function prettyPrintXml(raw: string | null | undefined): string {
  if (!raw) return "";
  // Heurística: si empieza con "0x" y sigue hex puro, es el hex-fallback del
  // backend (payload no-UTF-8). No es XML — devolver verbatim.
  if (/^0x[0-9a-fA-F]+$/.test(raw.trim())) return raw;

  try {
    // Normaliza el input: quita espacios entre tags para re-indentar limpio.
    const compact = raw
      .replace(/>\s+</g, "><")
      .replace(/\r?\n|\r/g, "")
      .trim();

    if (!compact.startsWith("<")) return raw;

    const tokens: string[] = [];
    let i = 0;
    while (i < compact.length) {
      if (compact[i] === "<") {
        // CDATA literal
        if (compact.startsWith("<![CDATA[", i)) {
          const end = compact.indexOf("]]>", i);
          if (end === -1) return raw;
          tokens.push(compact.slice(i, end + 3));
          i = end + 3;
          continue;
        }
        // Comment literal
        if (compact.startsWith("<!--", i)) {
          const end = compact.indexOf("-->", i);
          if (end === -1) return raw;
          tokens.push(compact.slice(i, end + 3));
          i = end + 3;
          continue;
        }
        const end = compact.indexOf(">", i);
        if (end === -1) return raw;
        tokens.push(compact.slice(i, end + 1));
        i = end + 1;
      } else {
        // Texto entre tags (no debería existir después del replace de arriba,
        // salvo que sea content directo).
        const end = compact.indexOf("<", i);
        if (end === -1) {
          tokens.push(compact.slice(i));
          i = compact.length;
        } else {
          tokens.push(compact.slice(i, end));
          i = end;
        }
      }
    }

    let depth = 0;
    const indent = "  ";
    const lines: string[] = [];
    for (let j = 0; j < tokens.length; j++) {
      const t = tokens[j];
      if (!t) continue;

      const isDecl = t.startsWith("<?") && t.endsWith("?>");
      const isComment = t.startsWith("<!--");
      const isCdata = t.startsWith("<![CDATA[");
      const isSelfClosing = t.startsWith("<") && t.endsWith("/>");
      const isClosing = t.startsWith("</");
      const isOpening =
        t.startsWith("<") && !isDecl && !isComment && !isCdata && !isSelfClosing && !isClosing;

      // Caso "open + text + close" en 3 tokens contiguos → una sola línea.
      if (
        isOpening &&
        j + 2 < tokens.length &&
        tokens[j + 1] &&
        !tokens[j + 1]!.startsWith("<") &&
        tokens[j + 2]!.startsWith("</")
      ) {
        lines.push(indent.repeat(depth) + t + tokens[j + 1] + tokens[j + 2]);
        j += 2;
        continue;
      }

      if (isClosing) depth = Math.max(0, depth - 1);
      lines.push(indent.repeat(depth) + t);
      if (isOpening) depth += 1;
    }
    return lines.join("\n");
  } catch {
    return raw;
  }
}

/**
 * Pretty-print por stage. Convención:
 *   - `GCS_UPLOAD`, `ORCHESTRATOR`, `DLQ`, `WORKER_MESSAGING_RESPONSE` → JSON (Pub/Sub
 *     notification payload, comando del orchestrator o respuesta del API, siempre JSON).
 *   - `WORKER_MESSAGING_REQUEST` → XML (el worker-parser publica XML).
 *   - Cualquier otro stage o `null` → verbatim.
 */
export function prettyPrintForStage(
  raw: string | null | undefined,
  stage: string | null | undefined,
): string {
  if (!raw) return "";
  if (!stage) return raw;
  switch (stage) {
    case "GCS_UPLOAD":
    case "ORCHESTRATOR":
    case "DLQ":
    case "WORKER_MESSAGING_RESPONSE":
      return prettyPrintJson(raw);
    case "WORKER_MESSAGING_REQUEST":
      return prettyPrintXml(raw);
    default:
      return raw;
  }
}

/**
 * Extensión de archivo recomendada según el stage (para el nombre del download).
 * Fallback a `.txt` cuando no hay stage conocido.
 */
export function fileExtensionForStage(stage: string | null | undefined): string {
  switch (stage) {
    case "GCS_UPLOAD":
    case "ORCHESTRATOR":
    case "DLQ":
    case "WORKER_MESSAGING_RESPONSE":
      return "json";
    case "WORKER_MESSAGING_REQUEST":
      return "xml";
    default:
      return "txt";
  }
}

/**
 * MIME type recomendado según el stage (para el `Blob` del download).
 */
export function mimeTypeForStage(stage: string | null | undefined): string {
  switch (stage) {
    case "GCS_UPLOAD":
    case "ORCHESTRATOR":
    case "DLQ":
    case "WORKER_MESSAGING_RESPONSE":
      return "application/json";
    case "WORKER_MESSAGING_REQUEST":
      return "application/xml";
    default:
      return "text/plain";
  }
}
