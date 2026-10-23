# REST API Smoke Tests — `pos-entity-monitor`

Comandos `cURL` para probar manualmente los 5 endpoints de `/api/pipeline/**` del monitor. Pensado como checklist de validación tras un deploy, un bump de dependencias, o cuando quieras verificar que la pipeline está observable end-to-end.

- [Prerequisitos](#prerequisitos)
- [Notas de plataforma](#notas-de-plataforma)
- [0. Health check](#0-health-check-sanity)
- [1. `GET /api/pipeline/runs`](#1-get-apipelinepruns--listado-con-filtros--paginación)
- [2. `GET /api/pipeline/runs/{correlationId}`](#2-get-apipelinepipelineruns--detalle)
- [3. `GET /api/pipeline/runs/{correlationId}/items`](#3-get-apipelinepipelinerunscorrelationidItems--items-del-run)
- [4. `GET /api/pipeline/items/{fileName}`](#4-get-apipelinepipelineitemsfilename--detalle-del-item)
- [5. `GET /api/pipeline/events`](#5-get-apipelineevents--eventos-filtro-obligatorio)
- [6. CORS](#6-cors-opcional)
- [7. Smoke rápido con `jq`](#7-smoke-rápido-json-pretty-con-jq-opcional)
- [8. Flujo smoke completo (orden lógico)](#8-flujo-de-smoke-sugerido-orden-lógico)
- [Referencia rápida de valores enum](#referencia-rápida-de-valores-enum)
- [Shape de respuesta](#shape-de-respuesta)

## Prerequisitos

- Monitor arrancado en `http://localhost:8081` (puerto fijo del módulo; `/actuator/health` + `/api/pipeline/**` conviven ahí).
- Variables de entorno obligatorias cargadas (`GCP_PROJECT_ID`, `GOOGLE_APPLICATION_CREDENTIALS`, las 4 subscription IDs, `MONGODB_URI`). Ver `.env.example`.
- Opcional: `MONITOR_API_CORS_ORIGINS=http://localhost:3000` si vas a probar la sección de CORS.
- Datos reales en Mongo — para flujos end-to-end, haber subido al menos un `exrates/tdc.dat.txt` al bucket GCS (produce 1 run con 5 items).

## Notas de plataforma

> **Windows / PowerShell**: usa `curl.exe` explícito. En PowerShell `curl` es alias de `Invoke-WebRequest` y las flags son incompatibles.
>
> **PowerShell + URLs con `?` y `&`**: envuelve **siempre** la URL entera entre comillas dobles. Sin comillas, PowerShell interpreta `&` como separador de comandos y falla.
>
> **bash / zsh / WSL**: usa `curl` normal. Las comillas sobre la URL también son recomendables (evitan expansión de shell sobre `?`, `&`, `$`).

## 0. Health check (sanity)

```bash
curl.exe -s http://localhost:8081/actuator/health
# → {"status":"UP"}
```

## 1. `GET /api/pipeline/runs` — listado con filtros + paginación

```bash
# Listado sin filtros (defaults: page=0, pageSize=50, sort lastEventAt desc)
curl.exe -s "http://localhost:8081/api/pipeline/runs"

# Paginación explícita
curl.exe -s "http://localhost:8081/api/pipeline/runs?page=0&pageSize=10"

# Clamp silencioso al cap (max=200): pageSize=9999 → responde con pageSize:200
curl.exe -s "http://localhost:8081/api/pipeline/runs?pageSize=9999"

# Filtro por status
curl.exe -s "http://localhost:8081/api/pipeline/runs?status=COMPLETED"

# Filtro por entidad
curl.exe -s "http://localhost:8081/api/pipeline/runs?entity=exrates"

# Rango temporal sobre lastEventAt (ISO-8601 UTC con sufijo Z)
curl.exe -s "http://localhost:8081/api/pipeline/runs?from=2026-10-13T00:00:00Z&to=2026-10-13T23:59:59Z"

# Combinado
curl.exe -s "http://localhost:8081/api/pipeline/runs?status=COMPLETED&entity=exrates&pageSize=5"

# Error esperado — status inválido → 400 BAD_REQUEST
curl.exe -s -w "\nHTTP %{http_code}\n" "http://localhost:8081/api/pipeline/runs?status=NOT_A_STATUS"
```

## 2. `GET /api/pipeline/runs/{correlationId}` — detalle

```bash
# Reemplaza <CID> con un correlationId real
curl.exe -s "http://localhost:8081/api/pipeline/runs/<CID>"

# 404 esperado
curl.exe -s -w "\nHTTP %{http_code}\n" "http://localhost:8081/api/pipeline/runs/does-not-exist"
# → {"error":"NOT_FOUND","message":"PipelineRun not found: correlationId=does-not-exist","path":"/api/pipeline/runs/does-not-exist"}
# → HTTP 404
```

## 3. `GET /api/pipeline/runs/{correlationId}/items` — items del run

```bash
# Items del run (paginado, sort fileName asc)
curl.exe -s "http://localhost:8081/api/pipeline/runs/<CID>/items"

# Con filtro por status del item
curl.exe -s "http://localhost:8081/api/pipeline/runs/<CID>/items?status=ACCEPTED"
curl.exe -s "http://localhost:8081/api/pipeline/runs/<CID>/items?status=PARSED_PENDING"

# Paginación
curl.exe -s "http://localhost:8081/api/pipeline/runs/<CID>/items?page=0&pageSize=20"

# 404 si el run no existe (verificado ANTES de intentar los items)
curl.exe -s -w "\nHTTP %{http_code}\n" "http://localhost:8081/api/pipeline/runs/no-existe/items"
```

## 4. `GET /api/pipeline/items/{fileName}` — detalle del item

```bash
# El regex :.+ en el controller preserva la extensión .xml
curl.exe -s "http://localhost:8081/api/pipeline/items/exchangeRate-abc.xml"

# 404
curl.exe -s -w "\nHTTP %{http_code}\n" "http://localhost:8081/api/pipeline/items/gone.xml"
```

## 5. `GET /api/pipeline/events` — eventos (filtro OBLIGATORIO)

```bash
# Sin filtros → 400 BAD_REQUEST por diseño (evita scan global sobre la colección append-only)
curl.exe -s -w "\nHTTP %{http_code}\n" "http://localhost:8081/api/pipeline/events"
# → {"error":"BAD_REQUEST","message":"At least one filter is required: correlationId, listener, or stage", ...}

# Por correlationId
curl.exe -s "http://localhost:8081/api/pipeline/events?correlationId=<CID>"

# Por listener
curl.exe -s "http://localhost:8081/api/pipeline/events?listener=worker-messaging-request"

# Por stage
curl.exe -s "http://localhost:8081/api/pipeline/events?stage=ORCHESTRATOR"

# Filtro + rango temporal (sobre publishTime, sort asc)
curl.exe -s "http://localhost:8081/api/pipeline/events?listener=gcs-upload&from=2026-10-13T00:00:00Z&to=2026-10-13T23:59:59Z"

# Combinado
curl.exe -s "http://localhost:8081/api/pipeline/events?correlationId=<CID>&stage=WORKER_MESSAGING_RESPONSE"

# Stage inválido → 400
curl.exe -s -w "\nHTTP %{http_code}\n" "http://localhost:8081/api/pipeline/events?stage=NOT_A_STAGE"
```

## 6. CORS (opcional)

Sólo aplica si `MONITOR_API_CORS_ORIGINS` está poblado. Por default (env vacía) **no** se emiten headers CORS para ningún origin.

```bash
# Preflight con origin whitelisted → debería devolver Access-Control-Allow-Origin
curl.exe -s -i -X OPTIONS `
  -H "Origin: http://localhost:3000" `
  -H "Access-Control-Request-Method: GET" `
  http://localhost:8081/api/pipeline/runs

# Preflight con origin NO whitelisted → SIN Access-Control-Allow-Origin
curl.exe -s -i -X OPTIONS `
  -H "Origin: http://evil.example.com" `
  -H "Access-Control-Request-Method: GET" `
  http://localhost:8081/api/pipeline/runs

# /actuator/** NUNCA debería emitir CORS, aunque la env esté poblada
curl.exe -s -i -X OPTIONS `
  -H "Origin: http://localhost:3000" `
  -H "Access-Control-Request-Method: GET" `
  http://localhost:8081/actuator/health
```

> En bash reemplaza los backticks de PowerShell por backslashes `\` para continuación de línea.

## 7. Smoke rápido JSON-pretty con `jq` (opcional)

```bash
# Pretty-print + extraer sólo correlationIds del listado
curl.exe -s "http://localhost:8081/api/pipeline/runs?pageSize=5" | jq '.items[].correlationId'

# Contadores de un run
curl.exe -s "http://localhost:8081/api/pipeline/runs/<CID>" | jq '.counters'

# Eventos de un run agrupados por stage
curl.exe -s "http://localhost:8081/api/pipeline/events?correlationId=<CID>&pageSize=200" `
  | jq '.items | group_by(.stage) | map({stage: .[0].stage, count: length})'
```

## 8. Flujo de smoke sugerido (orden lógico)

```powershell
# 1) ¿Está arriba?
curl.exe -s http://localhost:8081/actuator/health

# 2) ¿Hay runs?
curl.exe -s "http://localhost:8081/api/pipeline/runs?pageSize=5"

# 3) Toma el primer correlationId y guárdalo
$cid = (curl.exe -s "http://localhost:8081/api/pipeline/runs?pageSize=1" | ConvertFrom-Json).items[0].correlationId
Write-Host "correlationId = $cid"

# 4) Detalle del run
curl.exe -s "http://localhost:8081/api/pipeline/runs/$cid"

# 5) Items del run
curl.exe -s "http://localhost:8081/api/pipeline/runs/$cid/items"

# 6) Eventos del run — para un run exrates completo esperas 12:
#    1 gcs-upload + 1 orchestrator + 5 worker-messaging-request + 5 worker-messaging-response
curl.exe -s "http://localhost:8081/api/pipeline/events?correlationId=$cid&pageSize=200"

# 7) Un item individual (toma un fileName del paso 5)
$fileName = (curl.exe -s "http://localhost:8081/api/pipeline/runs/$cid/items?pageSize=1" | ConvertFrom-Json).items[0].fileName
curl.exe -s "http://localhost:8081/api/pipeline/items/$fileName"
```

Equivalente bash:

```bash
# 3) Guardar correlationId
CID=$(curl -s "http://localhost:8081/api/pipeline/runs?pageSize=1" | jq -r '.items[0].correlationId')
echo "correlationId = $CID"

# 4-6) resto análogo
curl -s "http://localhost:8081/api/pipeline/runs/$CID"
curl -s "http://localhost:8081/api/pipeline/runs/$CID/items"
curl -s "http://localhost:8081/api/pipeline/events?correlationId=$CID&pageSize=200"
```

## Referencia rápida de valores enum

| Parámetro | Valores válidos |
|---|---|
| `?status=` (runs) | `UPLOADED`, `DISPATCHED`, `IN_PROGRESS`, `COMPLETED`, `PARTIAL`, `STALLED` |
| `?status=` (items) | `PARSED`, `PARSED_PENDING`, `ACCEPTED`, `REJECTED` |
| `?stage=` (events) | `GCS_UPLOAD`, `ORCHESTRATOR`, `WORKER_MESSAGING_REQUEST`, `WORKER_MESSAGING_RESPONSE` |
| `?listener=` (events) | `gcs-upload`, `orchestrator-exrates`, `worker-messaging-request`, `worker-messaging-response` |
| `?from=` / `?to=` | ISO-8601 UTC con sufijo `Z` (p.ej. `2026-10-13T00:00:00Z`) |
| `?page=` | 0-based; valores negativos se tratan como 0 |
| `?pageSize=` | Default 50, cap 200; `pageSize > cap` se clampa silenciosamente (no 400) |

## Shape de respuesta

**Listados (`/runs`, `/runs/{cid}/items`, `/events`)** devuelven un envelope uniforme:

```json
{
  "items": [ /* array de DTOs */ ],
  "totalCount": 42,
  "page": 0,
  "pageSize": 10
}
```

**Detalles (`/runs/{cid}`, `/items/{fileName}`)** devuelven el DTO directamente, sin envelope.

**Errores (todos los códigos no-2xx)** devuelven:

```json
{
  "error": "NOT_FOUND" | "BAD_REQUEST" | "INTERNAL_ERROR",
  "message": "mensaje legible",
  "path": "/api/pipeline/..."
}
```

**Timestamps**: siempre ISO-8601 UTC con sufijo `Z` (Jackson 3.x default en Boot 4.1).
