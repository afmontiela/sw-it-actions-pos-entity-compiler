import { describe, expect, it } from "vitest";
import { buildPrefixedRedirect, buildRunItemRoutePath } from "@/app/routes";
import { buildRepublishDlqEventPath } from "@/api/apiSlice";

/**
 * `buildPrefixedRedirect` es el helper puro detrás de los redirects de
 * retrocompat (`/runs/:cid`, `/runs/:cid/items/:fileName`, `/items/:fileName`,
 * `/events`, `/events/:eventId`, `/dlq` → `/monitoring/...`). Pin del contrato con
 * tests puros; el componente `<RedirectWithPathPrefix>` que lo wrappea se
 * cubre indirectamente via smoke manual.
 */
describe("buildPrefixedRedirect", () => {
  it("prefija el pathname sin tocar la querystring", () => {
    expect(buildPrefixedRedirect("/monitoring", "/runs/abc-123", "")).toBe(
      "/monitoring/runs/abc-123",
    );
  });

  it("conserva la querystring tal cual (filtros de /events)", () => {
    expect(
      buildPrefixedRedirect(
        "/monitoring",
        "/events",
        "?correlationId=xyz&listener=gcs-upload",
      ),
    ).toBe("/monitoring/events?correlationId=xyz&listener=gcs-upload");
  });

  it("maneja path que no empieza con slash (defensive)", () => {
    expect(buildPrefixedRedirect("/monitoring", "runs/abc", "")).toBe(
      "/monitoring/runs/abc",
    );
  });

  it("strip trailing slash del prefix para evitar //", () => {
    expect(buildPrefixedRedirect("/monitoring/", "/runs/abc", "")).toBe(
      "/monitoring/runs/abc",
    );
  });

  it("manejo del root path (unlikely redirect, pero no debe crashear)", () => {
    expect(buildPrefixedRedirect("/monitoring", "/", "")).toBe(
      "/monitoring/",
    );
  });

  it("items path con punto (fileName tipo exchangeRate-abc.xml)", () => {
    expect(
      buildPrefixedRedirect(
        "/monitoring",
        "/items/exchangeRate-abc.xml",
        "",
      ),
    ).toBe("/monitoring/items/exchangeRate-abc.xml");
  });

  it("run-scoped item path con punto (runs/:correlationId/items/price-batch-0-0.xml)", () => {
    expect(
      buildPrefixedRedirect(
        "/monitoring",
        "/runs/corr-999/items/price-batch-0-0.xml",
        "",
      ),
    ).toBe("/monitoring/runs/corr-999/items/price-batch-0-0.xml");
  });

  it("event detail con hex id (24-char)", () => {
    expect(
      buildPrefixedRedirect(
        "/monitoring",
        "/events/654ab1234567890abcdef123",
        "",
      ),
    ).toBe("/monitoring/events/654ab1234567890abcdef123");
  });

  it("dlq legacy path redirige a /monitoring/dlq", () => {
    expect(buildPrefixedRedirect("/monitoring", "/dlq", "")).toBe(
      "/monitoring/dlq",
    );
  });
});

describe("buildRunItemRoutePath", () => {
  it("construye ruta /monitoring/runs/:correlationId/items/:fileName codificando segmentos", () => {
    expect(
      buildRunItemRoutePath("230ce167-de50-4993", "price-batch-0-0.xml"),
    ).toBe("/monitoring/runs/230ce167-de50-4993/items/price-batch-0-0.xml");
  });
});

describe("buildRepublishDlqEventPath", () => {
  it("construye ruta POST /events/:eventId/republish codificando el eventId", () => {
    expect(buildRepublishDlqEventPath("654ab1234567890abcdef123")).toBe(
      "/events/654ab1234567890abcdef123/republish",
    );
  });
});
