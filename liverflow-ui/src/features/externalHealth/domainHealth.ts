import type {
  ExternalEndpoint,
  ExternalEndpointStatus,
} from "./externalHealthSlice";

/**
 * Regla determinística worst-wins para calcular la salud agregada de un dominio
 * a partir de los endpoints externos que tiene asociados (`endpointNames`) y el
 * estado actual del slice `externalHealth`:
 *
 * 1. Si `!hasReceivedSnapshot` o `endpointNames.length === 0` → `"UNKNOWN"`.
 * 2. Si algún endpoint asociado está en `"DOWN"` → `"DOWN"`.
 * 3. Si algún endpoint asociado no figura en `endpointsMap` o está en `"UNKNOWN"` → `"UNKNOWN"`.
 * 4. Si todos los endpoints asociados están en `"UP"` → `"UP"`.
 */
export function aggregateDomainHealth(
  endpointNames: readonly string[],
  endpointsMap: Record<string, ExternalEndpoint>,
  hasReceivedSnapshot: boolean,
): ExternalEndpointStatus {
  if (!hasReceivedSnapshot || endpointNames.length === 0) {
    return "UNKNOWN";
  }

  let anyUnknown = false;
  for (const name of endpointNames) {
    const entry = endpointsMap[name];
    if (!entry || entry.status === "UNKNOWN") {
      anyUnknown = true;
    } else if (entry.status === "DOWN") {
      return "DOWN";
    }
  }

  return anyUnknown ? "UNKNOWN" : "UP";
}
