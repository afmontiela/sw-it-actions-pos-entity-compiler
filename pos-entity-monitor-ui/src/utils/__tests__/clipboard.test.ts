import { describe, expect, it, vi } from "vitest";
import { copyToClipboard } from "@/utils/clipboard";

describe("copyToClipboard", () => {
  it("invoca el writer inyectado con el texto exacto", async () => {
    const writer = vi.fn().mockResolvedValue(undefined);
    await copyToClipboard("hola", writer);
    expect(writer).toHaveBeenCalledTimes(1);
    expect(writer).toHaveBeenCalledWith("hola");
  });

  it("propaga el rechazo del writer", async () => {
    const writer = vi.fn().mockRejectedValue(new Error("permission denied"));
    await expect(copyToClipboard("hola", writer)).rejects.toThrow("permission denied");
  });

  it("lanza si no hay writer disponible (env sin navigator.clipboard)", async () => {
    // En vitest env=node, globalThis.navigator no tiene clipboard por default.
    // Pasar null fuerza el fallback → error.
    await expect(copyToClipboard("hola", null)).rejects.toThrow(/Clipboard API/);
  });
});
