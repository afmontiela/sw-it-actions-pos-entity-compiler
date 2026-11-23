# 10. Glosario

| Término | Significado |
| :--- | :--- |
| **ACK / NACK** | Respuesta a Pub/Sub tras procesar un mensaje. ACK: procesado, no lo reenvíes. NACK: falló, reenvíalo. El monitor responde ACK si el handler termina bien y NACK si lanza una excepción. |
| **Atributos** | Pares clave-valor que acompañan a un mensaje Pub/Sub, aparte del cuerpo. El monitor usa `x-correlation-id`, `x-file-name`, `x-module-name` y otros ([Contratos](07-contratos.md#cómo-se-relacionan-los-mensajes)). |
| **Aviso (frame)** | Mensaje que el backend envía por WebSocket para indicar que algo cambió (`run.updated`, `item.updated`…). No trae los datos; la UI los vuelve a pedir por REST. |
| **Chunk** | Parte de un archivo grande. El orchestrator divide el archivo y manda una orden por chunk, con `chunkIndex`, `startLine` y `endLine`. |
| **Cifra control** | Conteo de registros que viene en el encabezado del archivo. El orchestrator lo compara con los registros reales. Si no coinciden, la corrida aborta (`CONTROL_MISMATCH`). |
| **`correlationId`** | Identificador de una corrida. Lo asigna el orchestrator, viaja en todos los mensajes y es el `_id` de `pipelineRuns`. |
| **Corrida (run)** | El procesamiento completo de un archivo, desde que llega a GCS hasta la última respuesta de Estate Manager. Un documento en `pipelineRuns`. |
| **DLQ (Dead-Letter Queue)** | Tópico al que Pub/Sub manda un mensaje después de agotar sus reintentos. El monitor la escucha y permite reenviar el mensaje. |
| **Dominio** | Agrupación de negocio en la UI. Hoy sólo existe "Servicios Retail". Se configura en `monitor.domains.*`. |
| **Enactor** | Plataforma de punto de venta que usa Liverpool. Recibe datos en un XML de importación propio. |
| **Entidad** | Tipo de dato de negocio: tipos de cambio (`exrates`), precios (`prices`), tiendas, usuarios… |
| **Estate Manager** | Componente central de Enactor. Su REST API (`WebRestApi`) recibe los XML de importación. |
| **Etapa (stage)** | Paso del pipeline que generó un mensaje: `GCS_UPLOAD`, `ORCHESTRATOR_CONTROL`, `ORCHESTRATOR`, `PARSER_TELEMETRY`, `WORKER_PERSISTENCE`, `WORKER_MESSAGING_REQUEST`, `WORKER_MESSAGING_RESPONSE`, `DLQ`. |
| **Evento** | Un mensaje Pub/Sub tal como lo recibió el monitor. Un documento en `pipelineEvents`, que nunca se modifica (salvo la auditoría de reenvío DLQ). |
| **exrates** | Tipos de cambio. Primera entidad que monitoreó el sistema. |
| **Feature** | En el backend, una funcionalidad con su propio paquete y capas: `ingestion`, `query`, `realtime`, `probing`. |
| **GCS** | Google Cloud Storage. Ahí SAP deja los archivos; cada subida genera una notificación. |
| **Handler** | Clase que recibe los mensajes de un listener (`PubSubMessageHandler`). |
| **Hexagonal (puertos y adaptadores)** | Arquitectura en la que el dominio define interfaces (puertos) y la infraestructura las implementa (adaptadores). El dominio no conoce Spring ni Mongo. |
| **Ítem** | Un XML o lote enviado a Estate Manager dentro de una corrida. Un documento en `pipelineItems`. |
| **Listener** | Un suscriptor del monitor a una suscripción Pub/Sub, declarado en `monitor.pubsub.listeners.*`. Hay nueve. |
| **Lote (batch)** | En precios, un XML `<Batch>` que agrupa varios SKU. El worker los guarda en `priceBatches`. |
| **Messaging worker** | Servicio de Servicios Retail que toma los XML del tópico de request, los envía a Estate Manager y publica la respuesta. |
| **Orchestrator** | Servicio de Servicios Retail que valida el archivo, divide en chunks y da la orden a cada parser. |
| **Parser (worker parser)** | Servicio de Servicios Retail, uno por entidad, que lee un chunk, valida, guarda en Mongo y genera el XML. |
| **Polling** | Consultar el REST cada cierto tiempo. En la UI es el respaldo cuando el WebSocket no está conectado. |
| **prices** | Precios de producto. Entidad con chunks y lotes; tiene DLQ y lectura de `priceBatches`/`prices`. |
| **Proyección** | Cálculo del estado de una corrida o ítem a partir de los eventos. Lo hace `PipelineProjection`. |
| **Reconciliación** | Ajuste del estado de una corrida al consultarla. En precios: cerrar como `COMPLETED` una corrida en la que no cambió ningún precio. |
| **RTK Query** | Parte de Redux Toolkit que maneja llamadas HTTP y caché en la UI. |
| **Servicios Retail** | Conjunto de servicios en GCP que llevan los datos de SAP a Enactor. Este repo los observa. |
| **SKU** | Código de producto. |
| **Sondeo (probe)** | `GET` periódico a un endpoint externo para saber si responde. Cualquier respuesta HTTP es UP. |
| **Suscripción** | En Pub/Sub, el punto del que un consumidor lee los mensajes de un tópico. Cada consumidor necesita la suya. |
| **Telemetría** | Mensaje del parser con el conteo de registros leídos, válidos, inválidos y filtrados en un chunk. |
| **Tópico (topic)** | Canal de Pub/Sub donde se publican mensajes. Puede tener varias suscripciones. |
