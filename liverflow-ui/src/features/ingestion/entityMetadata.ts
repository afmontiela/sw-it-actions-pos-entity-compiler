/**
 * Metadata de presentación para las entidades conocidas del
 * {@code entity-compiler}. El backend expone la lista dinámica via
 * {@code GET /api/convert}; esta metadata enriquece cada entry con un nombre
 * humano, formato esperado del archivo y descripción corta.
 *
 * Si el backend expone una entidad nueva que NO está acá, el
 * {@link resolveEntityMetadata} devuelve un fallback genérico. Así el UI
 * nunca se rompe ante una entidad desconocida — simplemente la muestra con
 * un nombre neutro y el usuario puede seguir operando.
 *
 * Para añadir una entidad: una entry nueva en {@link KNOWN_ENTITIES}. Zero
 * cambios al código de los componentes.
 */

export type EntityFileFormat = "CSV" | "DAT" | "TXT" | "Desconocido";

/** Delimitador de campos que el backend espera para cada entidad. */
export type EntityDelimiter = "," | "|";

/**
 * Columna del schema de una entidad para el modo "Escribir manualmente".
 * El ORDEN importa — el backend parsea posicionalmente via
 * `TxtReaderBufferedImpl.read()` (DAT) o `OpenCsvReader` (CSV) y mapea
 * `fields[0]` → primer field del DTO, `fields[1]` → segundo, etc.
 *
 * No añadir ni reordenar columnas sin revisar el `*RecordMapper` del backend.
 */
export interface EntityColumn {
  /** Identificador estable para el estado React (no se emite al backend). */
  key: string;
  /** Label en UI (ES). También se usa como celda del header row si `includeHeader`. */
  label: string;
  /** Si el usuario DEBE llenarlo en toda fila no-vacía. Default false. */
  required?: boolean;
  /** Hint corto (title/tooltip del input). */
  hint?: string;
  /** Placeholder del input. */
  placeholder?: string;
}

export interface EntityMetadata {
  /** El `entity` del path (lowercase, igual al bean name del backend). */
  key: string;
  /** Nombre legible en UI (ES). */
  humanName: string;
  /** Formato esperado del archivo que se ingesta. */
  format: EntityFileFormat;
  /** Extensión default sugerida para el file picker (sin punto). */
  defaultExtension: string;
  /** Descripción corta (una línea) para las cards. */
  description: string;
  /** Emoji o label corto para el "ícono" de la card (3 chars max). */
  shortIcon: string;
  /**
   * Hint para el usuario sobre qué contiene el archivo. Más detallado que
   * {@link description}; aparece bajo el `FileDropZone` en la página de la
   * entidad.
   */
  fileHint: string;
  /**
   * Schema de columnas para el modo "Escribir manualmente". ORDEN
   * posicional — ver {@link EntityColumn}. El backend NO expone estos
   * nombres via REST; están duplicados aquí a propósito y se validan
   * sólo manualmente cuando se añade una entidad nueva.
   */
  columns: EntityColumn[];
  /** Delimitador exacto que el backend espera (ver {@code ReaderFactory}). */
  delimiter: EntityDelimiter;
  /**
   * Si el backend skip-ea la primera línea del archivo (header). Cuando
   * `true`, el serializer emite un primer registro con los `label` de las
   * columnas; cuando `false` emite sólo las filas de datos.
   */
  includeHeader: boolean;
}

/**
 * Fila del modo "Escribir manualmente": map de column.key → valor string.
 * Las columnas no mencionadas valen `""` (string vacío) al serializar.
 */
export type ManualEntryRow = Record<string, string>;

/**
 * Las 7 entidades hoy registradas en el {@code entity-compiler}
 * (`user`, `store`, `exchangerate`, `commercialhierarchy`, `letters`,
 * `employee`, `subbrand`). Nombres de bean y archivos XSD están congelados
 * en el backend; esta lista los replica para que el UI tenga nombres humanos.
 */
export const KNOWN_ENTITIES: Record<string, EntityMetadata> = {
  // user — CSV con header, 15 columnas; mapper rechaza fila con < 15.
  // Fuente del schema: `org.poscompiler.user.mapper.UserCsvRecordMapper`.
  user: {
    key: "user",
    humanName: "Usuarios",
    format: "CSV",
    defaultExtension: "csv",
    description: "Alta de usuarios del POS con roles y perfiles.",
    shortIcon: "👤",
    fileHint:
      "CSV con 15 columnas por fila (ver schema del compilador). Admite directorio con múltiples CSVs.",
    delimiter: ",",
    includeHeader: true,
    columns: [
      { key: "company", label: "Company", required: true, placeholder: "LVP" },
      { key: "store", label: "Store", required: true, placeholder: "0001" },
      { key: "operationString", label: "Operation", placeholder: "A" },
      { key: "modifyOS", label: "ModifyOS", placeholder: "N" },
      { key: "modifyApplication", label: "ModifyApp", placeholder: "N" },
      { key: "modifyOffline", label: "ModifyOffline", placeholder: "N" },
      { key: "userId", label: "UserId", required: true, placeholder: "jdoe" },
      { key: "userName", label: "UserName", placeholder: "John Doe" },
      { key: "osPassword", label: "OsPassword" },
      { key: "applicationPassword", label: "AppPassword" },
      { key: "offlinePassword", label: "OfflinePassword" },
      { key: "osPasswordExpired", label: "OsPwdExpired", placeholder: "N" },
      { key: "osTemplateId", label: "OsTemplate" },
      { key: "applicationTemplateId", label: "AppTemplate" },
      { key: "offlineTemplateId", label: "OfflineTemplate" },
    ],
  },

  // store — DAT pipe-separated con header. Backend declara 20 fields pero
  // sólo lee 9 (resto rellenado con "" por `TxtReaderBufferedImpl`). Mostramos
  // las 9 que importan; el serializer emite 9 pipes y el backend padea.
  // Fuente: `ReaderFactory.createLayoutTiendaReader` + `StoreDatDTO` builder.
  store: {
    key: "store",
    humanName: "Tiendas",
    format: "DAT",
    defaultExtension: "dat",
    description: "Catálogo de tiendas con sus direcciones y atributos.",
    shortIcon: "🏬",
    fileHint:
      "Archivo DAT separado por pipe (|), con header, 20 campos por fila (sólo 9 nombrados son leídos).",
    delimiter: "|",
    includeHeader: true,
    columns: [
      { key: "banner", label: "Banner", required: true, placeholder: "LIV" },
      {
        key: "retailerLocationDisplayName",
        label: "Nombre de la tienda",
        placeholder: "Liverpool Insurgentes",
      },
      { key: "storeNumber", label: "Store #", required: true, placeholder: "0001" },
      { key: "locationType", label: "Tipo de ubicación", placeholder: "STORE" },
      { key: "nodeType", label: "Node Type", placeholder: "LEAF" },
      { key: "address", label: "Dirección", placeholder: "Av. Insurgentes 1310" },
      { key: "city", label: "Ciudad", placeholder: "CDMX" },
      { key: "state", label: "Estado", placeholder: "CDMX" },
      { key: "postalCode", label: "C.P.", placeholder: "03230" },
    ],
  },

  // exchangerate — DAT coma, sin header, 3 fields; backend strip-ea comillas.
  // Fuente: `ReaderFactory.createLayoutExchangeRateReader` + `ExchangeRateDatDTO`.
  exchangerate: {
    key: "exchangerate",
    humanName: "Tipos de Cambio",
    format: "DAT",
    defaultExtension: "dat",
    description: "Tasas de cambio SAP → ISO (hacia MXN por default).",
    shortIcon: "💱",
    fileHint:
      "Archivo DAT separado por coma, 3 campos por fila (moneda, rate, unit), sin header.",
    delimiter: ",",
    includeHeader: false,
    columns: [
      { key: "currencyCode", label: "Moneda (SAP)", required: true, placeholder: "USD" },
      { key: "rate", label: "Rate", required: true, placeholder: "18.50" },
      { key: "unit", label: "Unidad", required: true, placeholder: "1" },
    ],
  },

  // commercialhierarchy — DAT pipe con header, 6 fields.
  // Fuente: `ReaderFactory.createLayoutMmGroupReader` + `CommercialHierarchyDatDTO`.
  commercialhierarchy: {
    key: "commercialhierarchy",
    humanName: "Jerarquía Comercial",
    format: "DAT",
    defaultExtension: "dat",
    description: "Grupos MM / jerarquías por marca y dirección.",
    shortIcon: "🏷️",
    fileHint:
      "Archivo DAT separado por pipe (|), con header, 6 campos por fila.",
    delimiter: "|",
    includeHeader: true,
    columns: [
      { key: "direccion", label: "Dirección", required: true, placeholder: "00001" },
      {
        key: "descDireccion",
        label: "Desc. Dirección",
        required: true,
        placeholder: "HOMBRE",
      },
      { key: "seccion", label: "Sección", placeholder: "001" },
      { key: "denominacionClase", label: "Denominación Clase" },
      { key: "grupoArt", label: "Grupo Art." },
      { key: "denomGrArtic", label: "Denom. Gr. Articulo" },
    ],
  },

  // letters — DAT pipe sin header, 2 fields (code, description).
  // Fuente: `ReaderFactory.createLayoutLetterReader` + `LetterGroupDatDTO`.
  letters: {
    key: "letters",
    humanName: "Letras",
    format: "DAT",
    defaultExtension: "dat",
    description: "Catálogo de letras / product groups básicos.",
    shortIcon: "🔤",
    fileHint:
      "Archivo DAT separado por pipe (|), sin header, 2 campos por fila (code, description).",
    delimiter: "|",
    includeHeader: false,
    columns: [
      { key: "code", label: "Code", required: true, placeholder: "A" },
      { key: "description", label: "Descripción", required: true, placeholder: "Letra A" },
    ],
  },

  // employee — DAT pipe sin header, 3 fields.
  // Fuente: `ReaderFactory.createLayoutEmployeeReader` + `EmployeeDTO` builder.
  employee: {
    key: "employee",
    humanName: "Empleados",
    format: "DAT",
    defaultExtension: "dat",
    description: "Catálogo de empleados del POS.",
    shortIcon: "👔",
    fileHint:
      "Archivo DAT separado por pipe (|), sin header, 3 campos (id, forename, surname).",
    delimiter: "|",
    includeHeader: false,
    columns: [
      { key: "idEmployee", label: "ID Empleado", required: true, placeholder: "E001" },
      { key: "forename", label: "Nombre", required: true, placeholder: "Juan" },
      { key: "surname", label: "Apellido", required: true, placeholder: "Pérez" },
    ],
  },

  // subbrand — DAT pipe sin header, 2 fields.
  // Fuente: `ReaderFactory.createLayoutSubbrandReader` + `SubbrandsDatDTO`.
  subbrand: {
    key: "subbrand",
    humanName: "Submarcas",
    format: "DAT",
    defaultExtension: "dat",
    description: "Catálogo de submarcas / brands secundarias.",
    shortIcon: "🏷",
    fileHint:
      "Archivo DAT separado por pipe (|), sin header, 2 campos (brandId, brandName).",
    delimiter: "|",
    includeHeader: false,
    columns: [
      { key: "brandId", label: "Brand ID", required: true, placeholder: "ZARA" },
      { key: "brandName", label: "Brand Name", required: true, placeholder: "Zara" },
    ],
  },
};

/**
 * Lookup con fallback: si el backend expone una entidad que no está en
 * {@link KNOWN_ENTITIES}, retorna una metadata genérica usando el key
 * como humanName. Garantiza que el UI nunca crashee ante entidades nuevas.
 */
export function resolveEntityMetadata(entityKey: string): EntityMetadata {
  const known = KNOWN_ENTITIES[entityKey];
  if (known) return known;
  // Capitalizar primer char para que la card no muestre "exrates" sino "Exrates".
  const capitalized =
    entityKey.length > 0
      ? entityKey.charAt(0).toUpperCase() + entityKey.slice(1)
      : "Entidad";
  return {
    key: entityKey,
    humanName: capitalized,
    format: "Desconocido",
    defaultExtension: "dat",
    description: `Entidad ${entityKey} (sin metadata local).`,
    shortIcon: "📦",
    fileHint:
      "Formato desconocido. Carga el archivo que el compilador espera para esta entidad.",
    // Entidades desconocidas no soportan el modo "Escribir manualmente"
    // (no sabemos qué columnas espera el backend). El UI debe esconder el tab.
    columns: [],
    delimiter: "|",
    includeHeader: false,
  };
}

/**
 * Fila vacía inicial — todas las columnas en "". Útil para seedear
 * {@link ManualEntryGrid} y para añadir filas desde el botón "Añadir fila".
 */
export function createEmptyRow(metadata: EntityMetadata): ManualEntryRow {
  const row: ManualEntryRow = {};
  for (const col of metadata.columns) {
    row[col.key] = "";
  }
  return row;
}

/**
 * Clasifica una fila como "no-vacía" si al menos una columna tiene contenido
 * (post-trim). Las filas vacías se ignoran en {@link serializeManualRows} y
 * no bloquean submit en {@link validateManualRows} — así "Añadir fila" sin
 * llenar nada no rompe nada.
 */
export function isRowNonEmpty(row: ManualEntryRow, metadata: EntityMetadata): boolean {
  return metadata.columns.some((c) => (row[c.key] ?? "").trim().length > 0);
}

/**
 * Resultado de {@link validateManualRows}. `nonEmptyRowCount` ayuda al UI a
 * decidir si mostrar "Añade al menos una fila" vs. "Falta llenar X campo".
 */
export interface ManualEntryValidation {
  ok: boolean;
  errors: string[];
  nonEmptyRowCount: number;
}

/**
 * Valida un conjunto de filas contra las columnas requeridas de la entidad.
 * Reglas:
 *   1. Debe haber al menos 1 fila no-vacía.
 *   2. Cada fila no-vacía debe tener TODAS las columnas `required: true` llenas.
 *   3. Ningún valor puede contener el delimitador (el backend no soporta escape).
 *   4. CSV: valores con `"` o `,` se escapan automáticamente en el serializer,
 *      pero newlines embebidos NO se soportan (el backend lee línea a línea).
 *
 * Pura; sin side effects. Testeable con env=node.
 */
export function validateManualRows(
  rows: ManualEntryRow[],
  metadata: EntityMetadata,
): ManualEntryValidation {
  const errors: string[] = [];
  const nonEmpty = rows.filter((r) => isRowNonEmpty(r, metadata));

  if (metadata.columns.length === 0) {
    errors.push(
      "Esta entidad no tiene schema local; usa el modo 'Subir archivo'.",
    );
    return { ok: false, errors, nonEmptyRowCount: 0 };
  }

  if (nonEmpty.length === 0) {
    errors.push("Añade al menos una fila con datos.");
    return { ok: false, errors, nonEmptyRowCount: 0 };
  }

  for (let i = 0; i < rows.length; i++) {
    const row = rows[i];
    if (!isRowNonEmpty(row, metadata)) continue; // filas vacías se ignoran al emitir

    const rowLabel = `Fila ${i + 1}`;
    for (const col of metadata.columns) {
      const raw = (row[col.key] ?? "").trim();
      if (col.required && raw.length === 0) {
        errors.push(`${rowLabel}: "${col.label}" es obligatorio.`);
      }
      // El backend splittea por delimitador sin mecanismo de escape; valores
      // con pipe/coma literal corromperían el parsing. Para CSV la coma SÍ se
      // puede escapar con comillas (lo hace el serializer), así que sólo
      // bloqueamos pipe cuando el delimiter es pipe.
      const rawValue = row[col.key] ?? "";
      if (metadata.delimiter === "|" && rawValue.includes("|")) {
        errors.push(
          `${rowLabel}: "${col.label}" contiene el carácter | que no se puede usar como texto en formato pipe-separated.`,
        );
      }
      if (/[\r\n]/.test(rawValue)) {
        errors.push(
          `${rowLabel}: "${col.label}" contiene saltos de línea que no están permitidos.`,
        );
      }
    }
  }

  return { ok: errors.length === 0, errors, nonEmptyRowCount: nonEmpty.length };
}

/**
 * Escapa un valor para serializarlo con `delimiter`. Reglas:
 *   - CSV (","): si el valor contiene `,`, `"` o whitespace significativo,
 *     se envuelve en comillas dobles y las comillas internas se duplican
 *     (RFC 4180). OpenCSV del backend parsea esto correctamente.
 *   - DAT pipe ("|"): no hay mecanismo de escape del backend; el serializer
 *     emite el valor tal cual. {@link validateManualRows} bloquea los que
 *     contengan `|` ANTES de llegar al serializer, así que aquí asumimos
 *     valores limpios.
 */
function escapeField(value: string, delimiter: EntityDelimiter): string {
  if (delimiter === ",") {
    if (/[",\r\n]/.test(value)) {
      return `"${value.replace(/"/g, '""')}"`;
    }
    return value;
  }
  // Pipe-separated: emitir verbatim (validateManualRows ya rechazó valores con `|`).
  return value;
}

/**
 * Convierte filas → texto plano en el formato exacto que espera el
 * {@code entity-compiler}. Reglas:
 *   - Columnas se emiten en el orden declarado por `metadata.columns`.
 *   - Filas totalmente vacías se omiten (no producen líneas).
 *   - Si {@code includeHeader} es `true`, la primera línea es el header con
 *     los `label` de las columnas (el backend lo skip-ea, así que su
 *     contenido es cosmético pero necesario para que la primera fila de
 *     datos no se interprete como header).
 *   - El separador de líneas es `\n` (Unix); funciona tanto en Windows como
 *     Linux porque `BufferedReader.readLine()` acepta ambos line endings.
 *
 * Pura; sin side effects. Testeable con env=node.
 */
export function serializeManualRows(
  rows: ManualEntryRow[],
  metadata: EntityMetadata,
): string {
  const lines: string[] = [];
  const { columns, delimiter, includeHeader } = metadata;

  if (includeHeader) {
    lines.push(columns.map((c) => escapeField(c.label, delimiter)).join(delimiter));
  }

  for (const row of rows) {
    if (!isRowNonEmpty(row, metadata)) continue;
    const values = columns.map((c) => escapeField(row[c.key] ?? "", delimiter));
    lines.push(values.join(delimiter));
  }

  return lines.join("\n");
}

/**
 * Formatea bytes como KB/MB/GB legible. Pura, sin dependencias; usada
 * por el `FileDropZone` para mostrar el peso del archivo seleccionado.
 */
export function formatFileSize(bytes: number): string {
  if (bytes < 0 || !Number.isFinite(bytes)) return "—";
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(1)} KB`;
  const mb = kb / 1024;
  if (mb < 1024) return `${mb.toFixed(2)} MB`;
  const gb = mb / 1024;
  return `${gb.toFixed(2)} GB`;
}

/**
 * Umbral de inline-render del XML generado. Si el XML pasa este tamaño,
 * `IngestionResult` muestra solo el placeholder "XML generado (X KB) —
 * descarga para ver" + botón Descargar, evitando congelar el browser.
 */
export const XML_INLINE_RENDER_THRESHOLD = 500_000;

/**
 * Build del nombre sugerido para la descarga del XML generado.
 * Usa `<entity>_<yyyyMMdd-HHmmss>.xml` para alinear con el prefix
 * del backend (que ya genera `users_YYYYMMDD_HHmmss.xml` server-side,
 * pero el UI recibe el XML raw).
 */
export function buildSuggestedDownloadName(
  entity: string,
  now: Date = new Date(),
): string {
  const pad = (n: number) => n.toString().padStart(2, "0");
  const yyyy = now.getFullYear();
  const MM = pad(now.getMonth() + 1);
  const dd = pad(now.getDate());
  const HH = pad(now.getHours());
  const mm = pad(now.getMinutes());
  const ss = pad(now.getSeconds());
  return `${entity}_${yyyy}${MM}${dd}-${HH}${mm}${ss}.xml`;
}
