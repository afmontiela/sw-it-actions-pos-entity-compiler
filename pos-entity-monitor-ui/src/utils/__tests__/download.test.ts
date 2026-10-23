import { describe, expect, it, vi } from "vitest";
import { downloadBlob, type DownloadAnchor, type DownloadEnvironment } from "@/utils/download";

function makeAnchor(): DownloadAnchor & {
  _clickCalls: number;
  _removeCalls: number;
} {
  const anchor = {
    href: "",
    download: "",
    rel: "",
    style: { display: "" },
    _clickCalls: 0,
    _removeCalls: 0,
    click() {
      this._clickCalls++;
    },
    remove() {
      this._removeCalls++;
    },
  };
  return anchor;
}

describe("downloadBlob", () => {
  it("crea un object URL, lo asigna al anchor con el fileName, dispara click y lo revoca", () => {
    const anchor = makeAnchor();
    const createObjectUrl = vi.fn().mockReturnValue("blob:local/abc");
    const revokeObjectUrl = vi.fn();
    const env: DownloadEnvironment = {
      createObjectUrl,
      revokeObjectUrl,
      createAnchor: () => anchor,
    };

    downloadBlob("payload text", "event-123.json", "application/json", env);

    // Blob construido con el contenido + mime esperado
    expect(createObjectUrl).toHaveBeenCalledTimes(1);
    const blobArg = createObjectUrl.mock.calls[0]![0] as Blob;
    expect(blobArg).toBeInstanceOf(Blob);
    expect(blobArg.type).toBe("application/json");
    expect(blobArg.size).toBe("payload text".length);

    // Anchor configurado y clickado
    expect(anchor.href).toBe("blob:local/abc");
    expect(anchor.download).toBe("event-123.json");
    expect(anchor.rel).toBe("noopener");
    expect(anchor._clickCalls).toBe(1);
    expect(anchor._removeCalls).toBe(1);

    // Object URL revocado al final (evita memory leak)
    expect(revokeObjectUrl).toHaveBeenCalledWith("blob:local/abc");
  });

  it("lanza si no hay environment disponible (vitest env=node sin override)", () => {
    expect(() =>
      downloadBlob("x", "f.txt", "text/plain", null),
    ).toThrow(/Download API no disponible/);
  });
});
