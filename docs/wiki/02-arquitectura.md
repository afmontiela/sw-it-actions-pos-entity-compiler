# 2. Arquitectura

## Vista de sistema

```mermaid
flowchart TB
    subgraph SR["Servicios Retail"]
        GCS["Bucket GCS<br/>(archivos SAP .dat)"]
        BQ["Vista BigQuery"]
        ORCH["Orchestrator"]
        PARSER["Worker-parser<br/>exrates / prices / ..."]
        MSG["Worker-messaging"]
        WMONGO[("MongoDB del worker<br/>priceBatches, prices")]
    end

    EM["Estate Manager<br/>(Enactor WebRestApi)"]

    subgraph PS["GCP Pub/Sub"]
        T1["notificaciones GCS"]
        T2["orchestrator.control"]
        T3["orchestrator.&lt;entidad&gt;"]
        T3D["DLQ de orchestrator.prices"]
        T4["parser.telemetry"]
        T5["worker.persistence"]
        T6["messaging request"]
        T7["messaging.resp"]
    end

    subgraph LF["LiverFlow"]
        BACK["liverflow-backend :8081"]
        MMONGO[("MongoDB del monitor<br/>pipelineEvents, pipelineRuns, pipelineItems")]
        UI["liverflow-ui :5173"]
        COMP["entity-compiler :8087"]
    end

    GCS --> T1
    BQ --> ORCH
    T1 --> ORCH
    ORCH --> T2
    ORCH --> T3
    T3 --> PARSER
    T3 -. "agota reintentos" .-> T3D
    PARSER --> T4
    PARSER --> WMONGO
    PARSER --> T5
    PARSER --> T6
    T6 --> MSG
    MSG --> EM
    MSG --> T7

    T1 & T2 & T3 & T3D & T4 & T5 & T6 & T7 -. "suscripción espejo" .-> BACK
    BACK <--> MMONGO
    BACK -. "sólo lectura" .-> WMONGO
    BACK -. "GET de salud" .-> EM
    BACK -. "reenvío DLQ" .-> T3
    UI -- "REST + WebSocket" --> BACK
    UI -- "REST" --> COMP
    COMP -. "POST XML" .-> EM
```

La base de datos del monitor y la del worker pueden ser la misma instancia: el monitor usa una sola `MONGODB_URI` y espera encontrar `priceBatches` y `prices` en esa base.

## Cómo se comunican los componentes

| Origen | Destino | Canal | Qué viaja | Dirección |
| :--- | :--- | :--- | :--- | :--- |
| Servicios Retail | liverflow-backend | Pub/Sub (9 suscripciones dedicadas, StreamingPull) | Copia de cada mensaje del pipeline | Entrada |
| liverflow-backend | MongoDB del monitor | Driver Mongo | Eventos crudos, corridas, ítems | Lectura y escritura |
| liverflow-backend | MongoDB del worker | Driver Mongo | XML de lotes y precios por SKU | Sólo lectura |
| liverflow-backend | Estate Manager | HTTP `GET` cada 30 s | Nada; sólo importa si responde | Salida |
| liverflow-backend | Tópico principal de `prices` | Pub/Sub publish | Mensaje recuperado de la DLQ | Salida, a pedido del operador |
| liverflow-ui | liverflow-backend | REST `/api/pipeline/**` | Corridas, ítems, eventos, dominios | Petición/respuesta |
| liverflow-backend | liverflow-ui | WebSocket `/ws/pipeline` | Avisos de que algo cambió; estado de salud | Push |
| liverflow-ui | entity-compiler | REST `/api/convert/**` | Archivo plano; regresa XML | Petición/respuesta |
| entity-compiler | Estate Manager | HTTP `POST /configuration/import/<archivo>?async=false` | XML generado | Salida, opcional (`post=true`) |

El detalle de cada contrato está en [Contratos](07-contratos.md).

## Principios de diseño

### 1. El monitor observa, no participa

Cada listener tiene su propia suscripción. Nunca se reutiliza la de un worker, porque Pub/Sub reparte los mensajes de una misma suscripción entre sus consumidores: el monitor se "robaría" mensajes que nunca llegarían a Enactor. Tampoco se comparte una suscripción entre dos listeners del monitor.

### 2. Cada mensaje se guarda tal cual y luego se proyecta

Todo mensaje recibido se agrega primero a `pipelineEvents` (registro append-only, con deduplicación por `listener + messageId`). Después, una proyección actualiza el estado agregado: la corrida (`pipelineRuns`) y sus ítems (`pipelineItems`). Así siempre se puede volver al mensaje original desde la UI.

### 3. Los mensajes llegan en cualquier orden y pueden repetirse

Pub/Sub no garantiza orden y reentrega si no hay ACK. La proyección tolera ambas cosas: un response que llega antes que su request, un comando del orquestador antes que la notificación de GCS, un chunk repetido. Ver [Recorrido de una corrida](03-recorrido-de-una-corrida.md#orden-y-reentregas).

### 4. ACK sólo si todo se guardó

El framework de listeners hace ACK cuando el handler termina sin excepción y NACK si lanza. Si Mongo falla a media escritura, el mensaje se reentrega y la deduplicación evita contarlo dos veces. No hay reintentos en código: los gobierna la suscripción (ackDeadline, maxDeliveryAttempts, DLQ).

### 5. REST es la fuente de verdad; WebSocket sólo avisa

El WebSocket no manda datos de negocio, sólo "la corrida X cambió". La UI, al recibirlo, vuelve a pedir esa corrida por REST. Si el WebSocket no está disponible, la UI cae a polling cada 5 s. Así no hay dos representaciones del mismo dato que puedan divergir.

### 6. Arranque fail-fast

Si falta una variable obligatoria, si una suscripción no llega a `RUNNING` en 10 s o si Mongo no responde, el backend no arranca. Se prefiere no arrancar a arrancar "sano" sin escuchar algo.

### 7. Núcleo sin framework

El backend sigue arquitectura hexagonal organizada por feature. El dominio (`core`) no importa Spring, Mongo, GCP ni Jackson; pruebas de arquitectura lo hacen cumplir. Ver [liverflow-backend](04-liverflow-backend.md#arquitectura-hexagonal-por-feature).

## Estructura del monorepo

```text
pom.xml                  parent-pom Maven: módulos entity-compiler y liverflow-backend
entity-compiler/         compilador (CLI + REST :8087)
liverflow-backend/       monitor (REST + WebSocket :8081)
liverflow-ui/            consola web (Node, fuera del build Maven)
openspec/                especificaciones y propuestas de cambio (OpenSpec)
docs/                    documentación; docs/wiki es la referencia vigente
```

`mvn clean package` en la raíz construye los dos módulos Java y no toca Node. `npm run build` en `liverflow-ui/` no necesita Java.

## Puertos

| Servicio | Puerto | Notas |
| :--- | :--- | :--- |
| entity-compiler | 8087 | Sólo en modo servidor (sin `-Dentity`). La UI asume 8080 por defecto; ver [problemas conocidos](06-entity-compiler.md#problemas-conocidos). |
| liverflow-backend | 8081 | REST, WebSocket y `/actuator/health` en el mismo puerto. |
| liverflow-ui (dev) | 5173 | `strictPort`: si está ocupado, Vite no arranca. |

Los tres pueden correr a la vez en una máquina.

## Limitaciones conocidas

- **Una sola instancia del monitor.** El fan-out del WebSocket y el registro de salud viven en memoria. Con varias réplicas, cada UI sólo vería los avisos de la réplica a la que está conectada y cada réplica haría su propio health check. Moverlo a un broker (Redis, Pub/Sub) está pendiente.
- **Sin autenticación en el monitor.** El compilador tiene un token compartido opcional; el monitor no. La protección es de red (VPN, proxy, firewall).
- **Sin CI ni contenedores** en el repo.
