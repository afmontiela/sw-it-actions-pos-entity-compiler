import { describe, expect, it } from "vitest";
import { entityCardClasses } from "@/features/ingestion/components/EntityCard";
import { dropZoneContainerClasses } from "@/features/ingestion/components/FileDropZone";
import {
  classifyIngestionError,
  shouldRenderInline,
} from "@/features/ingestion/components/IngestionResult";
import { tabButtonClasses } from "@/features/ingestion/components/IngestionTabs";
import { buildManualFileName } from "@/features/ingestion/EntityIngestionPage";
import {
  createEmptyRow,
  isRowNonEmpty,
  KNOWN_ENTITIES,
  resolveEntityMetadata,
  serializeManualRows,
  validateManualRows,
  type ManualEntryRow,
} from "@/features/ingestion/entityMetadata";

/**
 * Tests sobre las funciones puras extraídas de los componentes del feature
 * `ingestion/`. El `vitest.config.ts` usa `environment: "node"` — sin React
 * Testing Library ni jsdom. Afirmamos los contratos visibles sin montar los
 * componentes.
 */

describe("EntityCard.entityCardClasses", () => {
  it("usa tokens semánticos del tema (glass + border + lift hover)", () => {
    const out = entityCardClasses();
    expect(out).toContain("bg-gradient-card-glass");
    expect(out).toContain("border-glass");
    expect(out).toContain("rounded-2xl");
    expect(out).toContain("hover:shadow-lift");
    expect(out).toContain("hover:-translate-y-1");
  });

  it("respeta className extra", () => {
    const out = entityCardClasses("mt-10");
    expect(out).toContain("mt-10");
  });
});

describe("FileDropZone.dropZoneContainerClasses", () => {
  it("estado vacío sin drag → sunken bg + border contrast", () => {
    const out = dropZoneContainerClasses(false, false, false);
    expect(out).toContain("bg-background-sunken/60");
    expect(out).toContain("border-border-contrast");
    expect(out).not.toContain("cursor-not-allowed");
    expect(out).not.toContain("bg-primary-soft");
  });

  it("con archivo seleccionado → raised bg + border primary/40 + shadow", () => {
    const out = dropZoneContainerClasses(false, false, true);
    expect(out).toContain("bg-background-raised");
    expect(out).toContain("border-primary/40");
    expect(out).toContain("shadow-neon-sm");
  });

  it("arrastrando (no disabled) → primary bg + lift", () => {
    const out = dropZoneContainerClasses(true, false, false);
    expect(out).toContain("border-primary");
    expect(out).toContain("bg-primary-soft");
    expect(out).toContain("shadow-lift");
  });

  it("disabled → opacity + cursor-not-allowed, ignora dragging", () => {
    const out = dropZoneContainerClasses(true, true, false);
    expect(out).toContain("opacity-60");
    expect(out).toContain("cursor-not-allowed");
  });
});

describe("IngestionResult.classifyIngestionError", () => {
  it("404 → 'notFound'", () => {
    expect(classifyIngestionError({ status: 404 })).toBe("notFound");
  });
  it("401 → 'unauthorized' (categoría dedicada, no cae a 'server')", () => {
    expect(classifyIngestionError({ status: 401 })).toBe("unauthorized");
  });
  it("400 → 'badRequest'", () => {
    expect(classifyIngestionError({ status: 400 })).toBe("badRequest");
  });
  it("422 → 'business'", () => {
    expect(classifyIngestionError({ status: 422 })).toBe("business");
  });
  it("502 → 'postFailure'", () => {
    expect(classifyIngestionError({ status: 502 })).toBe("postFailure");
  });
  it("FETCH_ERROR/TIMEOUT_ERROR/PARSING_ERROR → 'network'", () => {
    expect(classifyIngestionError({ status: "FETCH_ERROR" })).toBe("network");
    expect(classifyIngestionError({ status: "TIMEOUT_ERROR" })).toBe("network");
    expect(classifyIngestionError({ status: "PARSING_ERROR" })).toBe("network");
  });
  it("500 u otro → 'server'", () => {
    expect(classifyIngestionError({ status: 500 })).toBe("server");
    expect(classifyIngestionError({ status: 503 })).toBe("server");
    expect(classifyIngestionError(null)).toBe("server");
  });
});

describe("IngestionResult.shouldRenderInline", () => {
  it("undefined/vacío → false", () => {
    expect(shouldRenderInline(undefined)).toBe(false);
    expect(shouldRenderInline("")).toBe(false);
  });
  it("≤ 500_000 chars → true", () => {
    expect(shouldRenderInline("abc")).toBe(true);
    expect(shouldRenderInline("a".repeat(500_000))).toBe(true);
  });
  it("> 500_000 chars → false (switch a modo descarga-only)", () => {
    expect(shouldRenderInline("a".repeat(500_001))).toBe(false);
    expect(shouldRenderInline("a".repeat(1_000_000))).toBe(false);
  });
});

// ─────────────────────────────────────────────────────────────────────────────
// Modo "Escribir manualmente": serializer, validator y row helpers.
// Cobertura por entidad representativa (una por delimiter + header combo).
// ─────────────────────────────────────────────────────────────────────────────

describe("entityMetadata.createEmptyRow", () => {
  it("devuelve un row con todas las columnas en ''", () => {
    const row = createEmptyRow(KNOWN_ENTITIES.exchangerate);
    expect(row).toEqual({ currencyCode: "", rate: "", unit: "" });
  });
  it("entidad sin schema → row vacío {}", () => {
    const fallback = resolveEntityMetadata("unknown-x");
    expect(createEmptyRow(fallback)).toEqual({});
  });
});

describe("entityMetadata.isRowNonEmpty", () => {
  const meta = KNOWN_ENTITIES.exchangerate;
  it("todas las columnas vacías → false", () => {
    expect(isRowNonEmpty({ currencyCode: "", rate: "", unit: "" }, meta)).toBe(false);
    expect(isRowNonEmpty({ currencyCode: "   ", rate: "", unit: "" }, meta)).toBe(false);
  });
  it("al menos una columna con contenido tras trim → true", () => {
    expect(isRowNonEmpty({ currencyCode: "USD", rate: "", unit: "" }, meta)).toBe(true);
    expect(isRowNonEmpty({ currencyCode: "", rate: "18.5", unit: "" }, meta)).toBe(true);
  });
});

describe("entityMetadata.serializeManualRows (DAT pipe sin header: letters)", () => {
  const meta = KNOWN_ENTITIES.letters;

  it("1 fila → 1 línea pipe-separated, sin header", () => {
    const out = serializeManualRows(
      [{ code: "A", description: "Letra A" }],
      meta,
    );
    expect(out).toBe("A|Letra A");
  });

  it("2 filas → 2 líneas separadas por \\n", () => {
    const out = serializeManualRows(
      [
        { code: "A", description: "Letra A" },
        { code: "B", description: "Letra B" },
      ],
      meta,
    );
    expect(out).toBe("A|Letra A\nB|Letra B");
  });

  it("fila vacía intermedia se omite silenciosamente", () => {
    const out = serializeManualRows(
      [
        { code: "A", description: "Letra A" },
        { code: "", description: "" },
        { code: "B", description: "Letra B" },
      ],
      meta,
    );
    expect(out).toBe("A|Letra A\nB|Letra B");
  });

  it("todas las filas vacías → string vacío (serializer no juzga, lo bloquea validateManualRows)", () => {
    const out = serializeManualRows(
      [{ code: "", description: "" }, { code: "", description: "" }],
      meta,
    );
    expect(out).toBe("");
  });
});

describe("entityMetadata.serializeManualRows (DAT pipe CON header: commercialhierarchy)", () => {
  const meta = KNOWN_ENTITIES.commercialhierarchy;

  it("primera línea = header con labels, después los datos", () => {
    const row: ManualEntryRow = {
      direccion: "00001",
      descDireccion: "HOMBRE",
      seccion: "001",
      denominacionClase: "ClaseA",
      grupoArt: "G1",
      denomGrArtic: "Grupo 1",
    };
    const out = serializeManualRows([row], meta);
    const [header, data] = out.split("\n");
    expect(header).toBe(
      "Dirección|Desc. Dirección|Sección|Denominación Clase|Grupo Art.|Denom. Gr. Articulo",
    );
    expect(data).toBe("00001|HOMBRE|001|ClaseA|G1|Grupo 1");
  });
});

describe("entityMetadata.serializeManualRows (CSV: exchangerate y user)", () => {
  it("exchangerate: 3 campos comma-separated SIN header, no requiere escape", () => {
    const out = serializeManualRows(
      [{ currencyCode: "USD", rate: "18.50", unit: "1" }],
      KNOWN_ENTITIES.exchangerate,
    );
    expect(out).toBe("USD,18.50,1");
  });

  it("CSV: valor con coma se envuelve en comillas (RFC 4180)", () => {
    const out = serializeManualRows(
      [
        {
          company: "LVP",
          store: "0001",
          operationString: "A",
          modifyOS: "N",
          modifyApplication: "N",
          modifyOffline: "N",
          userId: "jdoe",
          userName: "Doe, John",
          osPassword: "",
          applicationPassword: "",
          offlinePassword: "",
          osPasswordExpired: "N",
          osTemplateId: "",
          applicationTemplateId: "",
          offlineTemplateId: "",
        },
      ],
      KNOWN_ENTITIES.user,
    );
    // La celda userName="Doe, John" tiene coma → debe venir quoted. El header
    // va en la línea 1 y los datos en la línea 2; buscamos el valor escapado.
    expect(out).toContain(`"Doe, John"`);
    // Verificamos también que el header se emitió primero.
    const [header] = out.split("\n");
    expect(header).toContain("Company");
  });

  it('CSV: valor con comilla doble se escapa duplicándola ("" dentro de "...")', () => {
    const out = serializeManualRows(
      [{ currencyCode: 'U"SD', rate: "1", unit: "1" }],
      KNOWN_ENTITIES.exchangerate,
    );
    expect(out).toBe('"U""SD",1,1');
  });

  it("CSV: valor con newline se envuelve en comillas (aunque validateManualRows lo bloquea antes)", () => {
    const out = serializeManualRows(
      [{ currencyCode: "A\nB", rate: "1", unit: "1" }],
      KNOWN_ENTITIES.exchangerate,
    );
    // Serializer no juzga; sólo escapa. El validator rechaza antes.
    expect(out).toBe('"A\nB",1,1');
  });
});

describe("entityMetadata.serializeManualRows (store: 9 columnas visibles, backend padea 11)", () => {
  it("emite exactamente 9 campos pipe-separated — el padding es responsabilidad del backend", () => {
    const row: ManualEntryRow = {
      banner: "LIV",
      retailerLocationDisplayName: "Insurgentes",
      storeNumber: "0001",
      locationType: "STORE",
      nodeType: "LEAF",
      address: "Av. 1",
      city: "CDMX",
      state: "CDMX",
      postalCode: "03230",
    };
    const out = serializeManualRows([row], KNOWN_ENTITIES.store);
    const [, data] = out.split("\n");
    expect(data.split("|")).toHaveLength(9);
    expect(data).toBe("LIV|Insurgentes|0001|STORE|LEAF|Av. 1|CDMX|CDMX|03230");
  });
});

describe("entityMetadata.validateManualRows", () => {
  const letters = KNOWN_ENTITIES.letters;
  const exrates = KNOWN_ENTITIES.exchangerate;

  it("sin filas no-vacías → !ok con mensaje 'Añade al menos una fila'", () => {
    const v = validateManualRows([{ code: "", description: "" }], letters);
    expect(v.ok).toBe(false);
    expect(v.nonEmptyRowCount).toBe(0);
    expect(v.errors[0]).toContain("al menos una fila");
  });

  it("fila con todos los requireds → ok", () => {
    const v = validateManualRows(
      [{ code: "A", description: "Letra A" }],
      letters,
    );
    expect(v.ok).toBe(true);
    expect(v.errors).toHaveLength(0);
    expect(v.nonEmptyRowCount).toBe(1);
  });

  it("fila sin un required → error nombrando columna y fila", () => {
    const v = validateManualRows(
      [{ code: "A", description: "" }],
      letters,
    );
    expect(v.ok).toBe(false);
    expect(v.errors.join(" ")).toMatch(/Fila 1.*Descripción/);
  });

  it("pipe-separated: valor con '|' literal se rechaza (backend no soporta escape)", () => {
    const v = validateManualRows(
      [{ code: "A|B", description: "x" }],
      letters,
    );
    expect(v.ok).toBe(false);
    expect(v.errors.join(" ")).toMatch(/\|/);
  });

  it("CSV: valor con coma NO se rechaza (el serializer lo escapa automáticamente)", () => {
    const v = validateManualRows(
      [{ currencyCode: "US,D", rate: "1", unit: "1" }],
      exrates,
    );
    expect(v.ok).toBe(true);
  });

  it("newlines embebidos se rechazan en cualquier delimiter", () => {
    const vPipe = validateManualRows(
      [{ code: "A\nB", description: "x" }],
      letters,
    );
    expect(vPipe.ok).toBe(false);
    const vCsv = validateManualRows(
      [{ currencyCode: "A\rB", rate: "1", unit: "1" }],
      exrates,
    );
    expect(vCsv.ok).toBe(false);
  });

  it("filas vacías entre filas con datos NO cuentan como error", () => {
    const v = validateManualRows(
      [
        { code: "A", description: "x" },
        { code: "", description: "" },
        { code: "B", description: "y" },
      ],
      letters,
    );
    expect(v.ok).toBe(true);
    expect(v.nonEmptyRowCount).toBe(2);
  });

  it("entidad sin schema → !ok con mensaje 'usa el modo subir archivo'", () => {
    const fallback = resolveEntityMetadata("unknown-x");
    const v = validateManualRows([{}], fallback);
    expect(v.ok).toBe(false);
    expect(v.errors[0]).toMatch(/schema local/);
  });
});

describe("EntityIngestionPage.buildManualFileName", () => {
  it("usa entity + extension del metadata", () => {
    expect(buildManualFileName("exchangerate", "dat")).toBe("exchangerate-manual.dat");
    expect(buildManualFileName("user", "csv")).toBe("user-manual.csv");
  });
  it("sanitiza caracteres no-alfanuméricos para evitar nombres de archivo inválidos", () => {
    expect(buildManualFileName("foo/../bar", "dat")).toBe("foobar-manual.dat");
  });
  it("entity vacía → fallback 'entity'", () => {
    expect(buildManualFileName("", "dat")).toBe("entity-manual.dat");
  });
});

describe("IngestionTabs.tabButtonClasses", () => {
  it("activo → border-primary + text-primary-light", () => {
    const out = tabButtonClasses(true, false);
    expect(out).toContain("border-primary");
    expect(out).toContain("text-primary-light");
    expect(out).not.toContain("border-transparent");
  });

  it("inactivo → border-transparent + hover styles", () => {
    const out = tabButtonClasses(false, false);
    expect(out).toContain("border-transparent");
    expect(out).toContain("text-foreground-muted");
    expect(out).not.toContain("opacity-40");
  });

  it("disabled → añade opacity-40 + cursor-not-allowed", () => {
    const out = tabButtonClasses(false, true);
    expect(out).toContain("opacity-40");
    expect(out).toContain("cursor-not-allowed");
  });
});
