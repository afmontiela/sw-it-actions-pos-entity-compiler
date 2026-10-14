/**
 * Helpers de formateo de timestamps.
 *
 * El backend serializa todos los `Instant` como ISO-8601 UTC con sufijo `Z`.
 * En la UI preferimos:
 *   - Visualización absoluta en UTC (sin convertir a zona local) para que
 *     coincida con los logs del backend.
 *   - Visualización relativa ("hace 5 min") para listas scaneables.
 */

export function formatUtc(iso: string | null | undefined): string {
  if (!iso) return "—";
  try {
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return iso;
    // "2026-10-13 17:19:09 UTC"
    const pad = (n: number) => n.toString().padStart(2, "0");
    const yyyy = d.getUTCFullYear();
    const mm = pad(d.getUTCMonth() + 1);
    const dd = pad(d.getUTCDate());
    const HH = pad(d.getUTCHours());
    const MM = pad(d.getUTCMinutes());
    const SS = pad(d.getUTCSeconds());
    return `${yyyy}-${mm}-${dd} ${HH}:${MM}:${SS} UTC`;
  } catch {
    return iso;
  }
}

export function formatRelative(iso: string | null | undefined): string {
  if (!iso) return "—";
  try {
    const then = new Date(iso).getTime();
    if (Number.isNaN(then)) return iso;
    const diffMs = Date.now() - then;
    const abs = Math.abs(diffMs);

    const seconds = Math.round(abs / 1000);
    const minutes = Math.round(seconds / 60);
    const hours = Math.round(minutes / 60);
    const days = Math.round(hours / 24);

    const past = diffMs >= 0;
    const suffix = past ? "atrás" : "en el futuro";

    if (seconds < 10) return "hace un momento";
    if (seconds < 60) return `hace ${seconds}s`;
    if (minutes < 60) return `hace ${minutes} min ${past ? "" : suffix}`;
    if (hours < 24) return `hace ${hours}h`;
    if (days < 30) return `hace ${days}d`;
    return formatUtc(iso);
  } catch {
    return iso;
  }
}

/**
 * Para labels de rangos: convierte un `Date` local a el string ISO que
 * los endpoints de `/api/pipeline/**` esperan (`from`/`to`).
 * Serializa como UTC con `Z`.
 */
export function toIsoUtc(date: Date): string {
  return new Date(
    Date.UTC(
      date.getFullYear(),
      date.getMonth(),
      date.getDate(),
      date.getHours(),
      date.getMinutes(),
      date.getSeconds(),
    ),
  )
    .toISOString()
    .replace(/\.\d{3}Z$/, "Z");
}
