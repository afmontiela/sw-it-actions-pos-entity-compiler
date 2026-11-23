import type { BatchExchange } from "@/features/runs/batchExchange";

export interface ResponseAckSignal {
  fileName: string | null;
  payloadRaw: string | null;
  attributes?: Record<string, string> | null;
  publishTime?: string | null;
}

export interface BatchAck {
  fileName: string;
  accepted: boolean;
  acceptedCount: number | null;
}

const BATCH_FILE = /^price-batch-(\d+)-(\d+)\.xml$/i;

export function canonicalBatchName(raw: string | null | undefined): string | null {
  if (raw == null) return null;
  const trimmed = raw.trim();
  if (trimmed === "") return null;
  const base = trimmed.split(/[/\\]/).pop() ?? trimmed;
  return base.toLowerCase();
}

export function batchCoords(raw: string | null | undefined): { chunk: number; seq: number } | null {
  const name = canonicalBatchName(raw);
  if (name == null) return null;
  const match = BATCH_FILE.exec(name);
  if (match == null) return null;
  return { chunk: Number(match[1]), seq: Number(match[2]) };
}

export function chunkSeqKey(chunk: number | null, seq: number | null): string | null {
  if (chunk == null || seq == null) return null;
  return `chunk:${chunk}:${seq}`;
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return value != null && typeof value === "object" && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

function statusCode(record: Record<string, unknown>): number | null {
  const raw = record.statusCode ?? record.httpStatus;
  if (typeof raw === "number" && Number.isFinite(raw)) return raw;
  if (typeof raw === "string" && raw.trim() !== "" && Number.isFinite(Number(raw))) {
    return Number(raw);
  }
  return null;
}

function statusText(record: Record<string, unknown>): string | null {
  return typeof record.status === "string" && record.status.trim() !== ""
    ? record.status.trim()
    : null;
}

function countIn(value: unknown): number {
  if (Array.isArray(value)) {
    return value.reduce((sum, child) => sum + countIn(child), 0);
  }
  const record = asRecord(value);
  if (record == null) return 0;
  const direct = record.acceptedCount;
  if (typeof direct === "number" && Number.isFinite(direct)) return direct;
  const body = record.responseBody;
  if (typeof body === "string") {
    try {
      return countIn(JSON.parse(body));
    } catch {
      return 0;
    }
  }
  if (body != null) return countIn(body);
  return 0;
}

function isFailed(record: Record<string, unknown>): boolean {
  const code = statusCode(record);
  if (code != null && code >= 400) return true;
  const status = statusText(record);
  if (status == null) return false;
  const upper = status.toUpperCase();
  return upper.includes("ERROR") || upper.includes("FAIL") || upper === "REJECTED";
}

function isSuccessful(record: Record<string, unknown>): boolean {
  if (isFailed(record)) return false;
  const code = statusCode(record);
  if (code != null && code >= 200 && code < 300) return true;
  const status = statusText(record);
  if (status == null) return false;
  const upper = status.toUpperCase();
  return upper === "OK" || upper === "SUCCESS" || upper === "ACCEPTED";
}

function readPayload(raw: string | null): unknown {
  if (raw == null || raw.trim() === "" || raw.startsWith("0x")) return null;
  try {
    return JSON.parse(raw);
  } catch {
    return null;
  }
}

/**
 * Última respuesta conocida por lote. El nombre dentro del payload gana
 * sobre el atributo, porque ese atributo a veces se repite en todos los mensajes.
 */
export function latestBatchAcks(signals: ResponseAckSignal[]): Map<string, BatchAck> {
  const ordered = [...signals].sort((a, b) =>
    (a.publishTime ?? "").localeCompare(b.publishTime ?? ""),
  );
  const map = new Map<string, BatchAck>();
  for (const signal of ordered) {
    const payload = readPayload(signal.payloadRaw);
    const record = asRecord(payload);
    const fromBody = record != null && typeof record.fileName === "string" ? record.fileName : null;
    const fileName = fromBody ?? signal.fileName;
    const canonical = canonicalBatchName(fileName);
    if (canonical == null) continue;

    const acceptedCount = countIn(payload);
    const accepted = record != null
      ? !isFailed(record) && (isSuccessful(record) || acceptedCount > 0)
      : acceptedCount > 0;
    if (record == null && acceptedCount <= 0 && signal.attributes?.status == null) {
      continue;
    }
    const attrStatus = signal.attributes?.status ?? signal.attributes?.Status;
    const acceptedFromAttr =
      record == null &&
      attrStatus != null &&
      (attrStatus.toUpperCase() === "OK" || attrStatus.toUpperCase() === "SUCCESS");
    if (record == null && !accepted && !acceptedFromAttr && acceptedCount <= 0) continue;

    const ack: BatchAck = {
      fileName: canonical,
      accepted: accepted || acceptedFromAttr,
      acceptedCount: acceptedCount > 0 ? acceptedCount : null,
    };
    map.set(canonical, ack);
    const coords = batchCoords(canonical);
    const key = coords == null ? null : chunkSeqKey(coords.chunk, coords.seq);
    if (key != null) map.set(key, ack);
  }
  return map;
}

export function ackForBatch(
  acks: Map<string, BatchAck>,
  fileName: string | null | undefined,
  chunkIndex?: number | null,
  batchSeq?: number | null,
): BatchAck | undefined {
  const canonical = canonicalBatchName(fileName);
  if (canonical != null) {
    const direct = acks.get(canonical);
    if (direct) return direct;
    const coords = batchCoords(canonical);
    if (coords) {
      const byName = acks.get(chunkSeqKey(coords.chunk, coords.seq) ?? "");
      if (byName) return byName;
    }
  }
  const key = chunkSeqKey(chunkIndex ?? null, batchSeq ?? null);
  return key == null ? undefined : acks.get(key);
}

export function overlayExchange(exchange: BatchExchange, ack: BatchAck | undefined): BatchExchange {
  if (ack == null) return exchange;
  if (ack.accepted) {
    const count =
      ack.acceptedCount != null && ack.acceptedCount > 0
        ? ack.acceptedCount
        : exchange.acceptedCount != null && exchange.acceptedCount > 0
          ? exchange.acceptedCount
          : null;
    return { ...exchange, responseLabel: "Aceptado", acceptedCount: count };
  }
  return { ...exchange, responseLabel: "Rechazado" };
}
