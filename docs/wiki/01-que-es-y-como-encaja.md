# 1. Qué es y cómo encaja

## El problema

Liverpool alimenta su punto de venta (**Enactor**, administrado desde **Estate Manager**) con entidades maestras: tipos de cambio, precios, tiendas, usuarios, jerarquía comercial, etc. Esas entidades nacen en SAP (archivos `.dat`) o en vistas de BigQuery y tienen que llegar a Enactor como XML.

La plataforma que hace ese viaje en producción se llama **Servicios Retail**. Es un conjunto de microservicios asíncronos conectados por Google Cloud Pub/Sub. Funciona, pero es opaca: cuando un archivo no llega a Enactor, nadie sabe si se perdió en el orquestador, si el parser rechazó líneas, si los precios ya estaban iguales en base de datos o si Estate Manager estaba caído. Para averiguarlo había que leer logs de varios servicios.

## Qué hay en este repositorio

Tres módulos, independientes entre sí en tiempo de ejecución:

| Módulo | Qué es | Puerto | Tecnología |
| :--- | :--- | :--- | :--- |
| [`liverflow-backend`](04-liverflow-backend.md) | **El monitor.** Escucha en silencio los mensajes de Servicios Retail, reconstruye cada corrida en MongoDB y la expone por REST y WebSocket. | 8081 | Java 21, Spring Boot 4.1, Spring Cloud GCP Pub/Sub, MongoDB |
| [`liverflow-ui`](05-liverflow-ui.md) | **La consola web.** Muestra las corridas en vivo, el diagrama del pipeline, los eventos crudos, la bandeja DLQ y la ingesta manual. | 5173 (dev) | React 18, TypeScript, Redux Toolkit / RTK Query, React Flow, Tailwind v4 |
| [`entity-compiler`](06-entity-compiler.md) | **El compilador de contingencia.** Convierte un archivo plano en XML de Enactor y, si se le pide, lo envía directo a Estate Manager. | 8087 (o CLI) | Java 21, Spring Boot 4.1, JAXB |

El nombre del repo y del pom raíz (`sw-it-actions-pos-entity-compiler`) es histórico: el proyecto empezó como el compilador y después creció el monitor.

## Cómo convive con Servicios Retail

La regla central: **LiverFlow no forma parte del camino productivo.** Servicios Retail no sabe que el monitor existe y no depende de él.

```mermaid
flowchart LR
    subgraph SR["Servicios Retail (otro equipo, otro despliegue)"]
        direction LR
        SAP["SAP .dat en GCS<br/>o vista BigQuery"] --> ORCH["Orchestrator"]
        ORCH --> PARSER["Worker-parser<br/>(uno por entidad)"]
        PARSER --> MSG["Worker-messaging"]
        MSG --> EM["Estate Manager<br/>(Enactor)"]
    end

    subgraph LF["Este repositorio"]
        BACK["liverflow-backend"]
        UI["liverflow-ui"]
        COMP["entity-compiler"]
    end

    SR -. "copia de cada mensaje<br/>(suscripciones espejo)" .-> BACK
    BACK -. "health check HTTP" .-> EM
    UI --> BACK
    UI --> COMP
    COMP -. "POST XML (opcional)" .-> EM
```

Concretamente:

1. **Observación pasiva.** Cada servicio de Servicios Retail publica en tópicos de Pub/Sub. Infraestructura crea, sobre esos mismos tópicos, **suscripciones dedicadas al monitor**. Pub/Sub entrega una copia de cada mensaje a cada suscripción, así que el worker productivo y el monitor reciben los mismos mensajes sin competir. Si el monitor se cae, el pipeline sigue; los mensajes se acumulan en sus suscripciones hasta que vuelva.
2. **Tópicos de monitoreo explícitos.** Además de escuchar el tráfico productivo, Servicios Retail publica tres tópicos pensados para el monitor: la cifra de control del orquestador, la telemetría de validación del parser y el resumen de persistencia del worker (ver [Contratos](07-contratos.md#pubsub)).
3. **Lectura, no escritura, de los datos de Servicios Retail.** El worker de precios guarda sus lotes y precios en MongoDB (`priceBatches`, `prices`). El monitor los lee bajo demanda para mostrar el XML de un lote o el detalle por SKU; nunca los modifica.
4. **Dos únicas acciones hacia afuera:**
   - Un `GET` periódico a Estate Manager para saber si está accesible.
   - Reenviar un mensaje de la Dead-Letter Queue (DLQ) al tópico principal cuando un operador lo pide desde la UI.
5. **El compilador es una vía alterna.** Cuando hay que cargar algo a mano (pipeline caído, entidad sin pipeline, prueba), el compilador genera el XML y lo puede enviar directo a Estate Manager. Esas cargas no pasan por Servicios Retail y por eso **no aparecen como corridas en el monitor**.

## Qué ve hoy el monitor

Las entidades que pasan por el pipeline completo y el monitor rastrea de punta a punta son **`exrates`** (tipos de cambio) y **`prices`** (precios). La salida del parser y la respuesta de Enactor viajan por tópicos compartidos por todas las entidades, pero el comando del orquestador llega por un tópico por entidad, y hoy sólo hay listener para esas dos.

Agregar una entidad al monitor es configuración más una clase pequeña; ver [Cómo contribuir](09-como-contribuir.md#añadir-una-entidad-al-monitor).

## Lo que este repositorio no hace

- No orquesta, parsea ni envía datos productivos. Eso es Servicios Retail.
- No tiene autenticación de usuarios en el monitor; el perímetro lo protege la red.
- No tiene CI ni Dockerfiles todavía. El único control automático es compilar y correr pruebas localmente.
- El compilador no participa en el monitoreo y el monitor no conoce al compilador. Sólo la UI habla con ambos.
