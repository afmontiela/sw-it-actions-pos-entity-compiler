/**
 * Registry en memoria de callbacks de retry asociados a un `actionId`.
 *
 * Lo usa `useGlobalErrorToast` para registrar un handler (p.ej. `refetch()`
 * de un hook de RTK Query) que el botón "Reintentar" del Toast invoca.
 *
 * Se mantiene fuera del store Redux porque el handler es una función
 * (no serializable); el store sólo guarda el `actionId` string.
 */
const registry = new Map<string, () => void>();

export function registerRetryHandler(id: string, handler: () => void): void {
  registry.set(id, handler);
}

export function getRetryHandler(id: string): (() => void) | undefined {
  return registry.get(id);
}

export function unregisterRetryHandler(id: string): void {
  registry.delete(id);
}
