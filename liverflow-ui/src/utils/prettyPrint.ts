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

export function prettyPrintXml(raw: string | null | undefined): string {
  if (!raw) return "";
  if (/^0x[0-9a-fA-F]+$/.test(raw.trim())) return raw;

  try {
    const compact = raw
      .replace(/>\s+</g, "><")
      .replace(/\r?\n|\r/g, "")
      .trim();

    if (!compact.startsWith("<")) return raw;

    const tokens: string[] = [];
    let i = 0;
    while (i < compact.length) {
      if (compact[i] === "<") {
        if (compact.startsWith("<![CDATA[", i)) {
          const end = compact.indexOf("]]>", i);
          if (end === -1) return raw;
          tokens.push(compact.slice(i, end + 3));
          i = end + 3;
          continue;
        }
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
        t.startsWith("<") &&
        !isDecl &&
        !isComment &&
        !isCdata &&
        !isSelfClosing &&
        !isClosing;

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
 *   - `GCS_UPLOAD`, `ORCHESTRATOR_CONTROL`, `ORCHESTRATOR`, `DLQ`, `PARSER_TELEMETRY`,
 *     `WORKER_PERSISTENCE`, `WORKER_MESSAGING_RESPONSE` → JSON.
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
    case "ORCHESTRATOR_CONTROL":
    case "ORCHESTRATOR":
    case "DLQ":
    case "PARSER_TELEMETRY":
    case "WORKER_PERSISTENCE":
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
    case "ORCHESTRATOR_CONTROL":
    case "ORCHESTRATOR":
    case "DLQ":
    case "PARSER_TELEMETRY":
    case "WORKER_PERSISTENCE":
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
    case "ORCHESTRATOR_CONTROL":
    case "ORCHESTRATOR":
    case "DLQ":
    case "PARSER_TELEMETRY":
    case "WORKER_PERSISTENCE":
    case "WORKER_MESSAGING_RESPONSE":
      return "application/json";
    case "WORKER_MESSAGING_REQUEST":
      return "application/xml";
    default:
      return "text/plain";
  }
}
