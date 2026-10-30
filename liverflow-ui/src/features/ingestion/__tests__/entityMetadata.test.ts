import { describe, expect, it } from "vitest";
import {
  buildSuggestedDownloadName,
  formatFileSize,
  KNOWN_ENTITIES,
  resolveEntityMetadata,
  XML_INLINE_RENDER_THRESHOLD,
} from "@/features/ingestion/entityMetadata";

describe("KNOWN_ENTITIES catálogo", () => {
  it("contiene las 7 entidades hoy registradas en el compiler", () => {
    const keys = Object.keys(KNOWN_ENTITIES).sort();
    expect(keys).toEqual([
      "commercialhierarchy",
      "employee",
      "exchangerate",
      "letters",
      "store",
      "subbrand",
      "user",
    ]);
  });

  it("cada metadata tiene los campos requeridos y key consistente con la llave", () => {
    for (const [key, meta] of Object.entries(KNOWN_ENTITIES)) {
      expect(meta.key).toBe(key);
      expect(meta.humanName.length).toBeGreaterThan(0);
      expect(meta.format).toMatch(/^(CSV|DAT|TXT|Desconocido)$/);
      expect(meta.defaultExtension.length).toBeGreaterThan(0);
      expect(meta.description.length).toBeGreaterThan(0);
      expect(meta.fileHint.length).toBeGreaterThan(0);
    }
  });
});

describe("resolveEntityMetadata", () => {
  it("devuelve la metadata conocida para una entidad del catálogo", () => {
    const meta = resolveEntityMetadata("exchangerate");
    expect(meta.humanName).toBe("Tipos de Cambio");
    expect(meta.format).toBe("DAT");
  });

  it("devuelve un fallback genérico para una entidad desconocida", () => {
    const meta = resolveEntityMetadata("prices");
    expect(meta.key).toBe("prices");
    expect(meta.humanName).toBe("Prices");
    expect(meta.format).toBe("Desconocido");
    expect(meta.description).toContain("prices");
  });

  it("maneja string vacío sin crashear", () => {
    const meta = resolveEntityMetadata("");
    expect(meta.humanName).toBe("Entidad");
    expect(meta.key).toBe("");
  });
});

describe("formatFileSize", () => {
  it("bytes < 1024 → B", () => {
    expect(formatFileSize(0)).toBe("0 B");
    expect(formatFileSize(500)).toBe("500 B");
    expect(formatFileSize(1023)).toBe("1023 B");
  });

  it("1024 ≤ bytes < 1048576 → KB con 1 decimal", () => {
    expect(formatFileSize(1024)).toBe("1.0 KB");
    expect(formatFileSize(2048)).toBe("2.0 KB");
    expect(formatFileSize(500 * 1024)).toBe("500.0 KB");
  });

  it("bytes ≥ 1048576 → MB con 2 decimales", () => {
    expect(formatFileSize(1024 * 1024)).toBe("1.00 MB");
    expect(formatFileSize(5 * 1024 * 1024)).toBe("5.00 MB");
  });

  it("bytes ≥ 1 GB → GB", () => {
    expect(formatFileSize(1024 * 1024 * 1024)).toBe("1.00 GB");
  });

  it("maneja NaN/-1 con '—'", () => {
    expect(formatFileSize(NaN)).toBe("—");
    expect(formatFileSize(-1)).toBe("—");
    expect(formatFileSize(Infinity)).toBe("—");
  });
});

describe("buildSuggestedDownloadName", () => {
  it("usa el patrón <entity>_<yyyyMMdd-HHmmss>.xml", () => {
    // Fijamos un Date determinista.
    const fixed = new Date(2026, 9, 22, 14, 7, 3); // 22 Oct 2026 14:07:03 local
    const name = buildSuggestedDownloadName("exchangerate", fixed);
    expect(name).toBe("exchangerate_20261022-140703.xml");
  });

  it("padea con ceros los campos single-digit", () => {
    const fixed = new Date(2026, 0, 5, 3, 7, 9); // 5 Jan 2026 03:07:09
    expect(buildSuggestedDownloadName("user", fixed)).toBe(
      "user_20260105-030709.xml",
    );
  });
});

describe("XML_INLINE_RENDER_THRESHOLD", () => {
  it("es 500_000 chars (consistente con el design D9)", () => {
    expect(XML_INLINE_RENDER_THRESHOLD).toBe(500_000);
  });
});
