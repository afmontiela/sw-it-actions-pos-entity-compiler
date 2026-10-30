import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  deriveWsUrlFromApiBase,
  resolveWsUrl,
  __test_internals,
} from "../realtimeConfig";

const { parseExplicitWsUrl, parseFallbackThreshold } = __test_internals;

describe("realtimeConfig.deriveWsUrlFromApiBase", () => {
  it("http → ws and appends /ws/pipeline", () => {
    expect(deriveWsUrlFromApiBase("http://localhost:8081")).toBe(
      "ws://localhost:8081/ws/pipeline",
    );
  });

  it("https → wss and appends /ws/pipeline", () => {
    expect(deriveWsUrlFromApiBase("https://monitor.example.com")).toBe(
      "wss://monitor.example.com/ws/pipeline",
    );
  });

  it("strips trailing slash before appending the WS path", () => {
    expect(deriveWsUrlFromApiBase("http://localhost:8081/")).toBe(
      "ws://localhost:8081/ws/pipeline",
    );
  });

  it("preserves subpath prefixes (reverse-proxy scenario)", () => {
    expect(deriveWsUrlFromApiBase("https://api.example.com/monitor")).toBe(
      "wss://api.example.com/monitor/ws/pipeline",
    );
  });

  it("leaves non-http schemes untouched (defensive)", () => {
    // Shouldn't happen in practice but we don't want to turn `ws://` into `wsws://`.
    expect(deriveWsUrlFromApiBase("ws://host")).toBe("ws://host/ws/pipeline");
  });
});

describe("realtimeConfig.parseExplicitWsUrl", () => {
  let warnSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
  });

  afterEach(() => {
    warnSpy.mockRestore();
  });

  it("returns null for undefined", () => {
    expect(parseExplicitWsUrl(undefined)).toBeNull();
    expect(warnSpy).not.toHaveBeenCalled();
  });

  it("returns null for empty string", () => {
    expect(parseExplicitWsUrl("")).toBeNull();
    expect(parseExplicitWsUrl("   ")).toBeNull();
    expect(warnSpy).not.toHaveBeenCalled();
  });

  it("accepts ws:// URLs", () => {
    expect(parseExplicitWsUrl("ws://localhost:8081/ws/pipeline")).toBe(
      "ws://localhost:8081/ws/pipeline",
    );
  });

  it("accepts wss:// URLs", () => {
    expect(parseExplicitWsUrl("wss://m.example.com/ws/pipeline")).toBe(
      "wss://m.example.com/ws/pipeline",
    );
  });

  it("warns and returns null for non-ws schemes", () => {
    expect(parseExplicitWsUrl("http://localhost:8081/ws/pipeline")).toBeNull();
    expect(warnSpy).toHaveBeenCalledTimes(1);
    expect(warnSpy.mock.calls[0]?.[0]).toContain("no empieza por ws:// o wss://");
  });
});

describe("realtimeConfig.parseFallbackThreshold", () => {
  let warnSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
  });

  afterEach(() => {
    warnSpy.mockRestore();
  });

  it("undefined → default 10_000", () => {
    expect(parseFallbackThreshold(undefined)).toBe(10_000);
  });

  it("empty string → default 10_000", () => {
    expect(parseFallbackThreshold("")).toBe(10_000);
  });

  it("valid positive integer is returned as-is", () => {
    expect(parseFallbackThreshold("5000")).toBe(5000);
    expect(parseFallbackThreshold("30000")).toBe(30000);
  });

  it("zero is accepted (immediate fallback)", () => {
    expect(parseFallbackThreshold("0")).toBe(0);
  });

  it("negative value is clamped to 0 with a warning", () => {
    expect(parseFallbackThreshold("-5")).toBe(0);
    expect(warnSpy).toHaveBeenCalledTimes(1);
    expect(warnSpy.mock.calls[0]?.[0]).toContain("clamped a 0");
  });

  it("non-numeric → default + warning", () => {
    expect(parseFallbackThreshold("ten seconds")).toBe(10_000);
    expect(warnSpy).toHaveBeenCalledTimes(1);
    expect(warnSpy.mock.calls[0]?.[0]).toContain("no es numérico");
  });
});

describe("realtimeConfig.resolveWsUrl", () => {
  let warnSpy: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
  });

  afterEach(() => {
    warnSpy.mockRestore();
  });

  it("explicit valid ws URL takes precedence", () => {
    expect(
      resolveWsUrl("ws://custom.example/socket", "http://ignored:8081"),
    ).toBe("ws://custom.example/socket");
  });

  it("falls back to derived URL when explicit is empty", () => {
    expect(resolveWsUrl("", "http://localhost:8081")).toBe(
      "ws://localhost:8081/ws/pipeline",
    );
  });

  it("falls back to derived URL when explicit is undefined", () => {
    expect(resolveWsUrl(undefined, "https://m.example.com")).toBe(
      "wss://m.example.com/ws/pipeline",
    );
  });

  it("falls back to derived URL when explicit uses a bad scheme (also warns)", () => {
    expect(
      resolveWsUrl("http://not-a-ws-url", "http://localhost:8081"),
    ).toBe("ws://localhost:8081/ws/pipeline");
    expect(warnSpy).toHaveBeenCalledTimes(1);
  });

  it("uses hardcoded default API base when both inputs are empty/undefined", () => {
    // DEFAULT_API_BASE_URL in the module = 'http://localhost:8081'.
    expect(resolveWsUrl(undefined, undefined)).toBe(
      "ws://localhost:8081/ws/pipeline",
    );
    expect(resolveWsUrl("", "")).toBe("ws://localhost:8081/ws/pipeline");
  });
});
