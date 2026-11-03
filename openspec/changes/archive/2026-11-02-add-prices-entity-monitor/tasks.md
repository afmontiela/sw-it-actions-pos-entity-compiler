## 1. Listener Pub/Sub `orchestrator-prices` y configuración del dominio `prices`

- [x] 1.1 Crear `liverflow-backend/src/main/java/org/poscompiler/liverflow/ingestion/inbound/orchestrator/PricesOrchestratorEventHandler.java` (`@Component("pricesOrchestratorEventHandler") implements PubSubMessageHandler`), análogo a `ExratesOrchestratorEventHandler`, logueando a `INFO` con prefijo `"orchestrator-prices event: "` y delegando a `IngestEventUseCase.ingest(PipelineStage.ORCHESTRATOR, "orchestrator-prices", ...)`.
- [x] 1.2 Registrar en `liverflow-backend/src/main/resources/application.yml`:
  - `monitor.pubsub.listeners.orchestrator-prices` con `subscription-id: ${ORCHESTRATOR_PRICES_SUBSCRIPTION_ID}` y `handler: pricesOrchestratorEventHandler`.
  - `monitor.timezone.sources.orchestrator-prices: ${TIMEZONE_ORCHESTRATOR_PRICES:America/Mexico_City}`.
  - `monitor.prices.batches-collection: ${PRICES_BATCHES_COLLECTION:priceBatches}` y `monitor.prices.items-collection: ${PRICES_ITEMS_COLLECTION:prices}`.
- [x] 1.3 Actualizar `liverflow-backend/.env.example`, `liverflow-backend/src/test/java/org/poscompiler/liverflow/LiverFlowApplicationTests.java` y `AGENTS.md` con `ORCHESTRATOR_PRICES_SUBSCRIPTION_ID`, `TIMEZONE_ORCHESTRATOR_PRICES`, `PRICES_BATCHES_COLLECTION` y `PRICES_ITEMS_COLLECTION`.
- [x] 1.4 Crear `liverflow-backend/src/test/java/org/poscompiler/liverflow/ingestion/inbound/orchestrator/PricesOrchestratorEventHandlerTest.java` validando el log line a `INFO`, la invocación a `IngestEventUseCase.ingest(PipelineStage.ORCHESTRATOR, "orchestrator-prices", ...)` y la propagación de `RuntimeException` para NACK. Verificar con `mvn -pl liverflow-backend -Dtest=PricesOrchestratorEventHandlerTest,LiverFlowApplicationTests test`.

## 2. Rediseño de `pipelineEvents` (sin XML duplicado) e identidad compuesta `{correlationId}:{fileName}` en `pipelineItems`

- [x] 2.1 Modificar `liverflow-backend/src/main/java/org/poscompiler/liverflow/ingestion/application/IngestEventService.java` en `buildCoreEvent(...)` para que cuando `stage == PipelineStage.WORKER_MESSAGING_REQUEST`, `payloadRaw` se persista como `null` (preservando `payloadRaw` en `GCS_UPLOAD`, `ORCHESTRATOR` y `WORKER_MESSAGING_RESPONSE`).
- [x] 2.2 Actualizar `liverflow-backend/src/main/java/org/poscompiler/liverflow/shared/persistence/model/PipelineItem.java` y `liverflow-backend/src/main/java/org/poscompiler/liverflow/ingestion/infra/mapper/PipelineItemDocumentMapper.java`:
  - Separar `@Id private String id` (`"{correlationId}:{fileName}"`) de `@Field("fileName") private String fileName` (`"price-batch-0-0.xml"` / `"exchangeRate-....xml"`).
  - En `PipelineItemDocumentMapper.toCore(doc)`: si `doc.getFileName()` es `null` (documento legacy donde `_id` era el `fileName`), usar `doc.getId()` como `fileName`.
- [x] 2.3 Actualizar `liverflow-backend/src/main/java/org/poscompiler/liverflow/ingestion/infra/MongoPipelineItemRepositoryAdapter.java` y `liverflow-backend/src/main/java/org/poscompiler/liverflow/shared/core/port/out/PipelineItemRepositoryPort.java`:
  - En `upsertRequest` y `upsertResponse`: usar `Query.query(Criteria.where("_id").is(correlationId + ":" + fileName))` y `.set("fileName", fileName)`.
  - Añadir `Optional<PipelineItem> findByCorrelationIdAndFileName(String correlationId, String fileName)` al puerto e implementarlo buscando por `_id = correlationId + ":" + fileName` con fallback a `{correlationId, _id: fileName}` para corridas legacy.
  - En `findByFileName(String fileName)`: buscar por `_id == fileName` o `fileName == fileName` ordenado por `ingestedAt DESC` (limit 1) para retrocompatibilidad de deep-links sin `correlationId`.
- [x] 2.4 Actualizar `liverflow-backend/src/main/java/org/poscompiler/liverflow/shared/persistence/MongoIndexInitializer.java` para crear en `pipelineItems` los índices `{correlationId: 1, fileName: 1}` y `{fileName: 1}` además de los existentes.
- [x] 2.5 Actualizar tests unitarios e integración de persistencia (`PipelineItemDocumentMapperTest`, `MongoPipelineItemRepositoryAdapterIntegrationTest`, `IngestEventServiceLogTest`) validando `payloadRaw == null` en `WORKER_MESSAGING_REQUEST`, clave compuesta `_id = "{correlationId}:{fileName}"` sin colisión entre dos corridas con `price-batch-0-0.xml`, y lectura retrocompatible. Verificar con `mvn -pl liverflow-backend -Dtest=PipelineItemDocumentMapperTest,IngestEventServiceLogTest test`.

## 3. Extracción de lotes `<Batch>` y reconciliación de corridas por lotes (`PipelineProjection`)

- [x] 3.1 Extender `IngestEventService.extractXmlData(String xmlPayload)` en `liverflow-backend/src/main/java/org/poscompiler/liverflow/ingestion/application/IngestEventService.java`:
  - Cuando el elemento raíz del XML es `<Batch>`, extraer únicamente metadatos ligeros: `rootElement: "Batch"`, `isBatch: true`, `itemElement` (nombre local del primer hijo elemento, p.ej. `"productPrice"`), `skuCount` (total de elementos hijos del batch) y `skus` (lista de `<sku>` o `@productId` únicos en el lote).
  - Mantener intacta la extracción clave-valor de hojas para XML individuales (`<exchangeRate>`, `<user>`, `<location>`, etc.).
- [x] 3.2 Actualizar `liverflow-backend/src/main/java/org/poscompiler/liverflow/ingestion/core/service/PipelineProjection.java`:
  - Soportar múltiples eventos `ORCHESTRATOR` por `correlationId` (multi-chunk en `prices`): conservar `totalExpected = Math.max(existingTotalExpected, endLine - startLine + 1)` o acumular rangos por `chunkIndex`, preservando `totalChunkCount` en el contexto/run.
  - Reconciliación de `status` en `reconcileStatus(...)`: para entidades por lote (`"prices".equalsIgnoreCase(entity)` o cuando los ítems de la corrida son lotes), considerar el envío completo cuando `parsed > 0 && responded >= parsed` (transicionando a `COMPLETED` si `failed == 0 && ok == parsed` o `PARTIAL` si `failed > 0`), sin exigir `responded >= totalExpected` porque `totalExpected` mide líneas del `.dat` y `parsed`/`responded` miden lotes XML.
- [x] 3.3 Añadir tests unitarios en `PipelineProjectionTest` y `IngestEventServiceLogTest` cubriendo: XML `<Batch><retail:productPrice>...</retail:productPrice></Batch>` con múltiples SKUs, múltiples eventos `ORCHESTRATOR` por `correlationId`, y transición `IN_PROGRESS` → `COMPLETED` / `PARTIAL` en corridas `prices` por lotes. Verificar con `mvn -pl liverflow-backend -Dtest=PipelineProjectionTest,IngestEventServiceLogTest test`.

## 4. Lectura on-demand de colecciones `priceBatches` y `prices` y nuevos endpoints REST en `query`

- [x] 4.1 Crear modelos puros en `liverflow-backend/src/main/java/org/poscompiler/liverflow/shared/core/model/`:
  - `PriceBatchDetail.java` (`record PriceBatchDetail(String correlationId, String enactorFileName, Integer batchSeq, Integer chunkIndex, String filePath, Integer skuCount, List<String> skus, String publishStatus, Instant publishedAt, String xmlContent)`).
  - `PriceSkuDetail.java` (`record PriceSkuDetail(String sku, String correlationId, boolean active, Instant createdAt, Instant updatedAt, PriceChannelDetail epl, PriceChannelDetail eplf)` + `record PriceChannelDetail(BigDecimal priceCents, String currencyId, Instant startDate, Instant endDate, String priceContext, Long revision, String publicationState, Instant publishedAt)`).
- [x] 4.2 Crear puerto de salida `liverflow-backend/src/main/java/org/poscompiler/liverflow/shared/core/port/out/PriceParserReadRepositoryPort.java` con:
  - `Optional<PriceBatchDetail> findBatchByCorrelationIdAndFileName(String correlationId, String enactorFileName)`
  - `List<PriceSkuDetail> findSkusBySkuList(List<String> skus)`
- [x] 4.3 Crear configuración `MonitorPricesProperties.java` (`@ConfigurationProperties(prefix = "monitor.prices")`) y el adaptador `liverflow-backend/src/main/java/org/poscompiler/liverflow/ingestion/infra/MongoPriceParserReadRepositoryAdapter.java` que consulta `mongoTemplate.getCollection(batchesCollection)` y `mongoTemplate.getCollection(itemsCollection)` (solo lectura) y mapea `org.bson.Document` → `PriceBatchDetail` / `PriceSkuDetail` (convirtiendo `Decimal128` a `BigDecimal` y `Date` a `Instant`). Añadir en `MongoIndexInitializer` índices idempotentes `{correlationId: 1, enactorFileName: 1}` sobre `batchesCollection` y `{sku: 1}` sobre `itemsCollection`.
- [x] 4.4 Extender `QueryPipelineItemUseCase` y `QueryPipelineItemService` en `liverflow-backend/src/main/java/org/poscompiler/liverflow/query/` con:
  - `findByCorrelationIdAndFileName(String correlationId, String fileName)`
  - `findBatchDetail(String correlationId, String fileName)`
  - `findBatchSkus(String correlationId, String fileName)` (resuelve los `skus` desde el `pipelineItem` o desde `priceBatches` y consulta `PriceParserReadRepositoryPort.findSkusBySkuList(skus)`).
- [x] 4.5 Exponer en `PipelineRunsController` y `PipelineItemsController` (`liverflow-backend/src/main/java/org/poscompiler/liverflow/query/inbound/rest/`):
  - `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}` → detalle del `PipelineItemResponse` dentro de esa corrida (`404` si no existe).
  - `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}/xml` → `PriceBatchXmlResponse` con `xmlContent` leído on-demand desde `priceBatches` (`404` si no existe).
  - `GET /api/pipeline/runs/{correlationId}/items/{fileName:.+}/skus` → `List<PriceSkuDetailResponse>` con los precios `epl` y `eplf` de cada SKU del lote desde `prices`.
  - `GET /api/pipeline/items/{fileName:.+}?correlationId=...` → soporte opcional de query param `correlationId` en el endpoint existente.
- [x] 4.6 Añadir tests unitarios y `@WebMvcTest` en `PipelineRunsControllerTest`, `PipelineItemsControllerTest` y `QueryPipelineItemServiceTest` verificando los 3 nuevos endpoints, el parámetro `?correlationId=` y respuestas `404`. Verificar con `mvn -pl liverflow-backend -Dtest=PipelineRunsControllerTest,PipelineItemsControllerTest,QueryPipelineItemServiceTest test`.

## 5. Soporte de lotes, tabla de SKUs (`epl`/`eplf`) y XML bajo demanda en `liverflow-ui`

- [x] 5.1 Actualizar tipos y cliente REST en `liverflow-ui/src/api/`:
  - Añadir interfaces `PriceBatchXmlResponse`, `PriceSkuDetail`, `PriceChannelDetail`.
  - Añadir funciones `fetchRunItemDetail(correlationId, fileName)`, `fetchRunItemBatchXml(correlationId, fileName)` y `fetchRunItemSkus(correlationId, fileName)`.
- [x] 5.2 Actualizar el router en `liverflow-ui/src/App.tsx` y los enlaces en `liverflow-ui/src/pages/RunDetail.tsx`:
  - Registrar la ruta `/monitoring/runs/:correlationId/items/:fileName` apuntando a `ItemDetail` (manteniendo `/monitoring/items/:fileName` y `/items/:fileName` para retrocompatibilidad).
  - En `RunDetail.tsx`, apuntar cada fila de ítem a `/monitoring/runs/${encodeURIComponent(run.correlationId)}/items/${encodeURIComponent(item.fileName)}`.
- [x] 5.3 Actualizar `liverflow-ui/src/pages/ItemDetail.tsx`:
  - Si `correlationId` está presente en los params de ruta (o query), cargar el ítem vía `fetchRunItemDetail(correlationId, fileName)`; si no, vía `fetchItemDetail(fileName)`.
  - Cuando `item.parsed?.data?.isBatch === true`: mostrar resumen del lote (`skuCount`, `itemElement`), cargar y renderizar la tabla de SKUs individuales (`sku`, `active`, precios `epl` y `eplf` con `priceCents`, `currencyId`, `revision`, `startDate`, `endDate`, `publicationState`), e incluir el botón `"Ver XML del batch"` que invoca `fetchRunItemBatchXml` bajo demanda y muestra el XML con opción de copiar.
- [x] 5.4 Añadir/actualizar tests de UI en `liverflow-ui/src/` (Vitest) para `ItemDetail` en modo lote (`isBatch: true`, tabla de SKUs y botón de carga de XML on-demand) y enlaces desde `RunDetail`. Verificar con `npm test -- --run` y `npm run build` en `liverflow-ui/`.

## 6. Verificación integral de arquitectura hexagonal y build del monorepo

- [x] 6.1 Ejecutar la suite completa de tests de arquitectura y unitarios de `liverflow-backend` (`CoreNoFrameworkImportsTest`, `ApplicationFrameworkWhitelistTest`, `IngestionFeatureBoundaryTest`, `QueryFeatureBoundaryTest` y todos los tests del módulo) con `mvn -pl liverflow-backend -am test`.
- [x] 6.2 Ejecutar el build completo del monorepo (`mvn clean test-compile`) y actualizar `AGENTS.md` con la documentación del listener `orchestrator-prices`, las colecciones `priceBatches` / `prices` de solo lectura y la clave compuesta `{correlationId}:{fileName}` en `pipelineItems`.
