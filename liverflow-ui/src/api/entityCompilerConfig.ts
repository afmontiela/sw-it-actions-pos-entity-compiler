/**
 * Config para hablar con el backend {@code entity-compiler} (puerto 8080
 * por default, diferente al puerto 8081 del monitor). Vive aislado del
 * {@link apiSlice} porque es un segundo origen con contrato HTTP distinto
 * (XML plano vs. JSON envelope del monitor).
 *
 * Env var: `VITE_ENTITY_COMPILER_URL` (sin trailing slash). Si no está
 * seteada, cae al default local `http://localhost:8080`.
 */
export function getEntityCompilerBaseUrl(): string {
  const raw = import.meta.env.VITE_ENTITY_COMPILER_URL as string | undefined;
  const base = raw && raw.trim().length > 0 ? raw.trim() : "http://localhost:8080";
  return base.replace(/\/$/, "");
}

export const ENTITY_COMPILER_API_ROOT = `${getEntityCompilerBaseUrl()}/api/convert`;

/**
 * Lee el token de autenticación que se enviará como header `Authorization`
 * en cada request al compiler.
 *
 * - Si `VITE_ENTITY_COMPILER_AUTH_TOKEN` está vacío o no seteado → retorna
 *   `null` y el UI NO manda el header `Authorization` (modo legacy — el
 *   compiler también está sin auth).
 * - Si está seteado → retorna el valor exacto que irá al header. Se espera
 *   que incluya el scheme ("Basic <base64>" o similar), porque el backend
 *   compara el valor del header completo contra `ENTITY_COMPILER_AUTH_TOKEN`.
 *
 * SEGURIDAD / caveat: las vars `VITE_*` se bakean en el bundle al momento
 * del build de Vite. Cualquiera con acceso al JS del UI puede extraer el
 * token. Para single-tenant / tool interna detrás de VPN/firewall esto es
 * aceptable; si en el futuro necesitas secreto real, hay que pasar a un
 * modelo de login por usuario con token efímero (OAuth/JWT emitido por un IdP).
 */
export function getEntityCompilerAuthToken(): string | null {
  const raw = import.meta.env.VITE_ENTITY_COMPILER_AUTH_TOKEN as string | undefined;
  if (!raw) return null;
  const trimmed = raw.trim();
  return trimmed.length > 0 ? trimmed : null;
}
