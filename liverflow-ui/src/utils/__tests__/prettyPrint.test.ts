import { describe, expect, it } from "vitest";
import {
  fileExtensionForStage,
  mimeTypeForStage,
  prettyPrintForStage,
  prettyPrintJson,
  prettyPrintXml,
} from "@/utils/prettyPrint";

describe("prettyPrintJson", () => {
  it("indenta JSON válido con 2 espacios", () => {
    expect(prettyPrintJson('{"a":1,"b":{"c":2}}')).toBe(
      '{\n  "a": 1,\n  "b": {\n    "c": 2\n  }\n}',
    );
  });

  it("devuelve verbatim si el input no es JSON", () => {
    expect(prettyPrintJson("not json")).toBe("not json");
  });

  it("devuelve verbatim si el input es el hex-fallback del backend", () => {
    expect(prettyPrintJson("0xff00ab")).toBe("0xff00ab");
  });

  it("devuelve string vacío para null / undefined / ''", () => {
    expect(prettyPrintJson(null)).toBe("");
    expect(prettyPrintJson(undefined)).toBe("");
    expect(prettyPrintJson("")).toBe("");
  });
});

describe("prettyPrintXml", () => {
  it("indenta XML simple con 2 espacios", () => {
    const input = "<a><b><c>x</c></b></a>";
    expect(prettyPrintXml(input)).toBe("<a>\n  <b>\n    <c>x</c>\n  </b>\n</a>");
  });

  it("respeta la declaración <?xml ...?>", () => {
    const input = '<?xml version="1.0" encoding="UTF-8"?><root><a>1</a></root>';
    const out = prettyPrintXml(input);
    expect(out.split("\n")[0]).toBe('<?xml version="1.0" encoding="UTF-8"?>');
    expect(out).toContain("<root>");
    expect(out).toContain("  <a>1</a>");
  });

  it("devuelve verbatim para el hex-fallback", () => {
    expect(prettyPrintXml("0xdeadbeef")).toBe("0xdeadbeef");
  });

  it("devuelve verbatim para input que no empieza con '<'", () => {
    expect(prettyPrintXml("not xml")).toBe("not xml");
  });

  it("devuelve string vacío para null / undefined / ''", () => {
    expect(prettyPrintXml(null)).toBe("");
    expect(prettyPrintXml(undefined)).toBe("");
    expect(prettyPrintXml("")).toBe("");
  });

  it("preserva self-closing tags sin cambiar depth", () => {
    const input = "<root><empty/><a>1</a></root>";
    const out = prettyPrintXml(input);
    expect(out).toContain("  <empty/>");
    expect(out).toContain("  <a>1</a>");
  });
});

describe("prettyPrintForStage", () => {
  it("rutea GCS_UPLOAD a JSON", () => {
    expect(prettyPrintForStage('{"ok":true}', "GCS_UPLOAD")).toContain('"ok": true');
  });

  it("rutea ORCHESTRATOR a JSON", () => {
    expect(prettyPrintForStage('{"ok":true}', "ORCHESTRATOR")).toContain('"ok": true');
  });

  it("rutea DLQ a JSON", () => {
    expect(prettyPrintForStage('{"ok":true}', "DLQ")).toContain('"ok": true');
  });

  it("rutea WORKER_MESSAGING_RESPONSE a JSON", () => {
    expect(prettyPrintForStage('{"ok":true}', "WORKER_MESSAGING_RESPONSE")).toContain(
      '"ok": true',
    );
  });

  it("rutea ORCHESTRATOR_CONTROL, PARSER_TELEMETRY y WORKER_PERSISTENCE a JSON", () => {
    expect(prettyPrintForStage('{"ok":true}', "ORCHESTRATOR_CONTROL")).toContain(
      '"ok": true',
    );
    expect(prettyPrintForStage('{"ok":true}', "PARSER_TELEMETRY")).toContain(
      '"ok": true',
    );
    expect(prettyPrintForStage('{"ok":true}', "WORKER_PERSISTENCE")).toContain(
      '"ok": true',
    );
  });

  it("rutea WORKER_MESSAGING_REQUEST a XML", () => {
    expect(prettyPrintForStage("<a><b>1</b></a>", "WORKER_MESSAGING_REQUEST")).toContain(
      "  <b>1</b>",
    );
  });

  it("stage desconocido o null devuelve verbatim", () => {
    expect(prettyPrintForStage('{"ok":true}', "UNKNOWN_STAGE")).toBe('{"ok":true}');
    expect(prettyPrintForStage('{"ok":true}', null)).toBe('{"ok":true}');
  });

  it("input vacío devuelve string vacío sin tocar el stage", () => {
    expect(prettyPrintForStage("", "GCS_UPLOAD")).toBe("");
    expect(prettyPrintForStage(null, "WORKER_MESSAGING_REQUEST")).toBe("");
  });
});

describe("fileExtensionForStage", () => {
  it("mapea los 5 stages conocidos", () => {
    expect(fileExtensionForStage("GCS_UPLOAD")).toBe("json");
    expect(fileExtensionForStage("ORCHESTRATOR")).toBe("json");
    expect(fileExtensionForStage("DLQ")).toBe("json");
    expect(fileExtensionForStage("WORKER_MESSAGING_RESPONSE")).toBe("json");
    expect(fileExtensionForStage("WORKER_MESSAGING_REQUEST")).toBe("xml");
  });

  it("fallback a 'txt' para stage desconocido", () => {
    expect(fileExtensionForStage("WEIRD")).toBe("txt");
    expect(fileExtensionForStage(null)).toBe("txt");
  });
});

describe("mimeTypeForStage", () => {
  it("mapea los 5 stages conocidos", () => {
    expect(mimeTypeForStage("GCS_UPLOAD")).toBe("application/json");
    expect(mimeTypeForStage("ORCHESTRATOR")).toBe("application/json");
    expect(mimeTypeForStage("DLQ")).toBe("application/json");
    expect(mimeTypeForStage("WORKER_MESSAGING_RESPONSE")).toBe("application/json");
    expect(mimeTypeForStage("WORKER_MESSAGING_REQUEST")).toBe("application/xml");
  });

  it("fallback a 'text/plain'", () => {
    expect(mimeTypeForStage(null)).toBe("text/plain");
  });
});
