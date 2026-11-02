import { describe, expect, it } from "vitest";
import { aggregateDomainHealth } from "../domainHealth";
import type { ExternalEndpoint } from "../externalHealthSlice";

function ep(
  name: string,
  status: ExternalEndpoint["status"],
): ExternalEndpoint {
  return {
    name,
    status,
    lastCheckedAt: "2026-10-30T12:00:00Z",
    changedAt: "2026-10-30T11:30:00Z",
  };
}

describe("aggregateDomainHealth", () => {
  it("devuelve UNKNOWN antes de recibir el primer snapshot de salud", () => {
    expect(
      aggregateDomainHealth(
        ["estate-manager"],
        { "estate-manager": ep("estate-manager", "UP") },
        false,
      ),
    ).toBe("UNKNOWN");
  });

  it("devuelve UNKNOWN cuando la lista de endpoints del dominio está vacía", () => {
    expect(
      aggregateDomainHealth(
        [],
        { "estate-manager": ep("estate-manager", "UP") },
        true,
      ),
    ).toBe("UNKNOWN");
  });

  it("devuelve UP cuando todos los endpoints asociados están UP", () => {
    expect(
      aggregateDomainHealth(
        ["estate-manager", "secondary-api"],
        {
          "estate-manager": ep("estate-manager", "UP"),
          "secondary-api": ep("secondary-api", "UP"),
        },
        true,
      ),
    ).toBe("UP");
  });

  it("devuelve DOWN si cualquiera de los endpoints asociados está DOWN (worst-wins)", () => {
    expect(
      aggregateDomainHealth(
        ["estate-manager", "secondary-api"],
        {
          "estate-manager": ep("estate-manager", "UP"),
          "secondary-api": ep("secondary-api", "DOWN"),
        },
        true,
      ),
    ).toBe("DOWN");
  });

  it("devuelve DOWN incluso si otro endpoint está UNKNOWN o ausente", () => {
    expect(
      aggregateDomainHealth(
        ["missing-ep", "estate-manager"],
        {
          "estate-manager": ep("estate-manager", "DOWN"),
        },
        true,
      ),
    ).toBe("DOWN");
  });

  it("devuelve UNKNOWN si algún endpoint está UNKNOWN y ninguno está DOWN", () => {
    expect(
      aggregateDomainHealth(
        ["estate-manager", "secondary-api"],
        {
          "estate-manager": ep("estate-manager", "UP"),
          "secondary-api": ep("secondary-api", "UNKNOWN"),
        },
        true,
      ),
    ).toBe("UNKNOWN");
  });

  it("devuelve UNKNOWN si un endpoint asociado no figura en el mapa del snapshot", () => {
    expect(
      aggregateDomainHealth(
        ["estate-manager", "unregistered-ep"],
        {
          "estate-manager": ep("estate-manager", "UP"),
        },
        true,
      ),
    ).toBe("UNKNOWN");
  });
});
