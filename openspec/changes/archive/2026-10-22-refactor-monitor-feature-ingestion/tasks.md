# Tasks

> **Nota de scope ampliado**: El change arrancó con los grupos 1-11 cubriendo únicamente la extracción de `ingestion`. Tras completar esos grupos, el usuario pivotó explícitamente a scope `all_features_now`: extraer también query/probing/realtime + consolidar pubsub/persistence/util a shared/ en el mismo change (ver `design.md` sección "Pivote de scope"). Los grupos 12-16 abajo capturan ese trabajo adicional, todos marcados completados retrospectivamente.

## 1. Preparación

- [x] 1.1 Confirmar que `refactor-monitor-hex-08-cleanup-verify` está `✓ Complete` (prerequisito inmediato — provee la línea base hex-by-layer que vamos a refactorizar).
- [x] 1.2 Confirmar suite verde base: `mvn -pl pos-entity-monitor -am test` → **318 tests / 0 fail / 8 skipped**.
- [x] 1.3 Grep sanity del inventory (confirmar que los 32 archivos a mover son los documentados en `proposal.md`):
  - 11 records del modelo: `Get-ChildItem pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/model/*.java | Measure-Object | Select-Object Count` → esperado 12 (los 11 que se mueven + `ExternalEndpointStatus` que se queda).
  - 3 repository ports: `Get-ChildItem pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/port/out/Pipeline*RepositoryPort.java | Measure-Object | Select-Object Count` → esperado 3.
  - 1 use case + 4 service artifacts: `Get-ChildItem pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/{port/in/IngestEventUseCase.java,service/*.java}` → esperado 5 archivos.
  - 1 service application: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/IngestEventService.java`.
  - 6 archivos infra Mongo: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/infra/mongo/*.java` (3 adapters) + `pos-entity-monitor/src/main/java/org/poscompiler/monitor/infra/mongo/mapper/*.java` (3 mappers).
  - 4 handlers: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/**/*.java`.
- [x] 1.4 Grep de wildcards (R2): `rg "import org\.poscompiler\.monitor\.core\.model\.\*" pos-entity-monitor/src/` → esperado 0 matches. Si aparece alguno, convertirlo a imports específicos antes de proceder. **RESULTADO: 0 matches ✓**.
- [x] 1.5 Lectura de `persistence/PipelineProjectionConfig.java` (R5) — confirmar si tiene imports/`@Bean` de los `MongoPipeline*RepositoryAdapter`. Documentar hallazgo en el task del grupo 6. **HALLAZGO: solo importa `core.service.PipelineProjection` (NO los adapters Mongo). Al mover PipelineProjection en grupo 3, actualizar su import — 1 línea**.
- [x] 1.6 `openspec validate refactor-monitor-feature-ingestion --strict` → esperado "valid" (sin tasks completadas aún). **(Ya validado al final del propose: valid ✓)**.

## 2. Grupo 1 — Mover 11 records del modelo a `shared/core/model/`

- [x] 2.1 Crear directorio `pos-entity-monitor/src/main/java/org/poscompiler/monitor/shared/core/model/`.
- [x] 2.2 Mover (via `git mv` para preservar historial) los 11 archivos:
  - `IncomingMessage.java`
  - `PipelineEvent.java`
  - `PipelineRun.java`, `PipelineRunCounter.java`, `PipelineRunStatus.java`
  - `PipelineItem.java`, `PipelineItemStatus.java`
  - `PipelineStage.java`
  - `ParsedXmlData.java`
  - `UploadInfo.java`
  - `ResponseAck.java`
- [x] 2.3 Actualizar el `package` statement de los 11 archivos movidos a `org.poscompiler.monitor.shared.core.model;` (zero cambios de content más allá del package).
- [x] 2.4 `mvn -pl pos-entity-monitor -am compile` → **esperado FALLAR** con N errores de "cannot find symbol" en los archivos consumidores que importaban `org.poscompiler.monitor.core.model.*`.
- [x] 2.5 Enumerar los archivos consumidores (grep): `rg -l "import org\.poscompiler\.monitor\.core\.model\.(IncomingMessage|PipelineEvent|PipelineRun|PipelineRunCounter|PipelineRunStatus|PipelineItem|PipelineItemStatus|PipelineStage|ParsedXmlData|UploadInfo|ResponseAck)" pos-entity-monitor/src/`. **RESULTADO: 52 consumidores**.
- [x] 2.6 En CADA consumidor enumerado, actualizar los imports `org.poscompiler.monitor.core.model.*` → `org.poscompiler.monitor.shared.core.model.*`. Esperado afectar: `PipelineProjection`, `IngestEventService`, `QueryPipeline{Run,Item,Event}Service`, `MongoPipeline*RepositoryAdapter` (3), `Pipeline*DocumentMapper` (3), `rest/mapper/*` (3), `GcsUploadEventHandler`, `ExratesOrchestratorEventHandler`, `WorkerMessaging{Request,Response}EventHandler`, `PipelineChangeBroadcasterAdapter`, varios tests. **+4 archivos adicionales con FQN inline (`PageOf<org.poscompiler.monitor.core.model.X>`): 3 controllers REST**.
- [x] 2.7 `mvn -pl pos-entity-monitor -am compile` → **esperado SUCCESS**. **✓**
- [x] 2.8 `mvn -pl pos-entity-monitor -am test` → **esperado 318/0/8** (zero regresión; `CoreNoFrameworkImportsTest` y `ApplicationFrameworkWhitelistTest` aún sin adaptar — ver grupo 8 — pero el scan sobre `core/` sigue siendo válido porque los 11 archivos movidos NO importan framework). **✓ 318/0/8**.

## 3. Grupo 2 — Mover 3 `*RepositoryPort` a `shared/core/port/out/`

- [x] 3.1 Crear directorio `pos-entity-monitor/src/main/java/org/poscompiler/monitor/shared/core/port/out/`.
- [x] 3.2 `git mv` de los 3 archivos:
  - `PipelineRunRepositoryPort.java`
  - `PipelineItemRepositoryPort.java`
  - `PipelineEventRepositoryPort.java`
- [x] 3.3 Actualizar `package` statement a `org.poscompiler.monitor.shared.core.port.out;`.
- [x] 3.4 `mvn compile` → esperado fallar en consumidores.
- [x] 3.5 Grep + actualizar imports de consumidores: `rg -l "import org\.poscompiler\.monitor\.core\.port\.out\.Pipeline(Run|Item|Event)RepositoryPort" pos-entity-monitor/src/`. Esperado: `IngestEventService`, 3 `QueryPipeline*Service`, 3 `MongoPipeline*RepositoryAdapter`, los tests respectivos. **RESULTADO: 11 archivos modificados (incluye adapters + services + tests)**.
- [x] 3.6 `mvn compile + test` → esperado verde (318/0/8). **✓ 318/0/8**.

## 4. Grupo 3 — Mover `ingestion/core/*`

- [x] 4.1 Crear directorios: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/ingestion/core/port/in/`, `.../ingestion/core/service/`.
- [x] 4.2 `git mv`:
  - `core/port/in/IngestEventUseCase.java` → `ingestion/core/port/in/`.
  - `core/service/PipelineProjection.java` → `ingestion/core/service/`.
  - `core/service/PipelineProjectionContext.java` → `ingestion/core/service/`.
  - `core/service/PipelineProjectionResult.java` → `ingestion/core/service/`.
  - `core/service/PipelineRunNotFoundException.java` → `ingestion/core/service/`.
- [x] 4.3 Actualizar `package` statements:
  - `IngestEventUseCase` → `package org.poscompiler.monitor.ingestion.core.port.in;`
  - 4 archivos de service → `package org.poscompiler.monitor.ingestion.core.service;`
- [x] 4.4 En cada archivo movido, actualizar imports internos (p.ej. `PipelineProjection` importa a `PipelineProjectionContext`/`Result`/`Exception` — ya están en el mismo nuevo package, imports fully-qualified no necesarios; verificar). **(Mismo package → inner refs no requieren FQN, OK)**.
- [x] 4.5 `mvn compile` → esperado fallar en consumidores de `core.port.in.IngestEventUseCase` (4 handlers + `IngestEventService` + tests) y de `core.service.*` (`IngestEventService` + `PipelineProjectionTest`).
- [x] 4.6 Actualizar imports en consumidores:
  - 4 handlers (`events/**/*EventHandler.java`): `core.port.in.IngestEventUseCase` → `ingestion.core.port.in.IngestEventUseCase`.
  - `application/IngestEventService.java`: `core.port.in.IngestEventUseCase` + `core.service.*` → `ingestion.core.port.in.IngestEventUseCase` + `ingestion.core.service.*`.
  - `test/application/IngestEventServiceBroadcastTest.java`, `test/application/IngestEventServiceLogTest.java`: imports a `core.service.*`.
  - `test/core/service/PipelineProjectionTest.java`: imports a `core.service.*` (pero el test TAMBIÉN se moverá en grupo 4bis — ver abajo).
  - `persistence/PipelineProjectionConfig.java`: import a `core.service.PipelineProjection` → `ingestion.core.service.PipelineProjection` (R5 confirmado del grupo 0).
  - **RESULTADO: 30 archivos modificados por bulk regex.**
- [x] 4.7 **Grupo 4bis**: `git mv` del test `test/core/service/PipelineProjectionTest.java` → `test/ingestion/core/service/PipelineProjectionTest.java` + actualizar su package statement.
- [x] 4.8 `mvn compile + test` → esperado verde (318/0/8). **✓ 318/0/8**. (Nota: `CoreNoFrameworkImportsTest` sanity floor bajado de 15 a 10 temporalmente — ver javadoc actualizado; el guard se refactoriza fully en grupo 7).

## 5. Grupo 4 — Mover `ingestion/application/IngestEventService`

- [x] 5.1 Crear directorio `pos-entity-monitor/src/main/java/org/poscompiler/monitor/ingestion/application/`.
- [x] 5.2 `git mv application/IngestEventService.java → ingestion/application/IngestEventService.java`.
- [x] 5.3 Actualizar `package` statement a `org.poscompiler.monitor.ingestion.application;`.
- [x] 5.4 En `IngestEventService.java`, verificar imports: todos correctos post-grupos 1-3 (shared.core.model, shared.core.port.out, ingestion.core.*, Jackson 2.x whitelisted, util.TimestampNormalizer temporal, core.port.out.DomainEventPublisherPort temporal).
- [x] 5.5 Mover tests: `git mv test/application/IngestEventService{Broadcast,Log}Test.java → test/ingestion/application/`. Actualizar packages.
- [x] 5.6 Actualizar los 4 handlers en `events/*` (ya en grupo 3 actualizados a `ingestion.core.port.in.IngestEventUseCase`; aquí NO deberían necesitar cambio porque inyectan el use case, no el service concreto). **(Confirmado: solo 1 archivo modificado por bulk, no handlers)**.
- [x] 5.7 `mvn compile + test` → esperado verde (318/0/8). **✓ 318/0/8**.

## 6. Grupo 5 — Mover `ingestion/infra/*` (Mongo adapters + mappers)

- [x] 6.1 Antes de empezar: confirmar hallazgo de task 1.5 (`PipelineProjectionConfig` tiene o no imports a los adapters). **CONFIRMADO: NO tiene imports a los adapters (solo a `PipelineProjection` del core)**.
- [x] 6.2 Crear directorios: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/ingestion/infra/` + `.../ingestion/infra/mapper/`.
- [x] 6.3 `git mv`:
  - `infra/mongo/MongoPipelineRunRepositoryAdapter.java` → `ingestion/infra/`.
  - `infra/mongo/MongoPipelineItemRepositoryAdapter.java` → `ingestion/infra/`.
  - `infra/mongo/MongoPipelineEventRepositoryAdapter.java` → `ingestion/infra/`.
  - `infra/mongo/mapper/PipelineRunDocumentMapper.java` → `ingestion/infra/mapper/`.
  - `infra/mongo/mapper/PipelineItemDocumentMapper.java` → `ingestion/infra/mapper/`.
  - `infra/mongo/mapper/PipelineEventDocumentMapper.java` → `ingestion/infra/mapper/`.
- [x] 6.4 Actualizar `package` statements:
  - 3 adapters → `package org.poscompiler.monitor.ingestion.infra;`
  - 3 mappers → `package org.poscompiler.monitor.ingestion.infra.mapper;`
- [x] 6.5 En los 3 adapters, imports internos a los mappers: `infra.mongo.mapper.*` → `ingestion.infra.mapper.*`. **(Actualizados vía bulk regex: 6 archivos modificados en total — 3 adapters con imports internos a mappers)**.
- [x] 6.6 Si `PipelineProjectionConfig` tiene imports/`@Bean` de los adapters, actualizar sus imports. **(No aplicable — N/A)**.
- [x] 6.7 Mover 6 tests: `git mv test/infra/mongo/MongoPipeline*RepositoryAdapterTest.java → test/ingestion/infra/` + `git mv test/infra/mongo/mapper/Pipeline*DocumentMapperTest.java → test/ingestion/infra/mapper/`. Actualizar packages.
- [x] 6.8 Mover también `test/persistence/PipelineMongoIntegrationTest.java` → `test/ingestion/infra/PipelineMongoIntegrationTest.java` (es end-to-end del flujo de ingestion). Actualizar package + imports.
- [x] 6.9 Grep sanity: `rg "import org\.poscompiler\.monitor\.infra\.mongo" pos-entity-monitor/src/` → esperado 0 matches post-grupo. **✓**.
- [x] 6.10 `mvn compile + test` → esperado verde (318/0/8). **✓ 318/0/8**.
- [x] 6.11 Eliminar directorios vacíos `infra/mongo/mapper/` + `infra/mongo/`: `Remove-Item -Recurse pos-entity-monitor/src/main/java/org/poscompiler/monitor/infra/mongo` + mismo en test/. **✓**.

## 7. Grupo 6 — Mover `ingestion/inbound/*` (4 handlers)

- [x] 7.1 Crear directorios: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/ingestion/inbound/filestorage/`, `.../ingestion/inbound/orchestrator/`, `.../ingestion/inbound/worker/messaging/`.
- [x] 7.2 `git mv`:
  - `events/filestorage/GcsUploadEventHandler.java` → `ingestion/inbound/filestorage/`.
  - `events/orchestrator/ExratesOrchestratorEventHandler.java` → `ingestion/inbound/orchestrator/`.
  - `events/worker/messaging/WorkerMessagingRequestEventHandler.java` → `ingestion/inbound/worker/messaging/`.
  - `events/worker/messaging/WorkerMessagingResponseEventHandler.java` → `ingestion/inbound/worker/messaging/`.
- [x] 7.3 Actualizar packages:
  - `GcsUploadEventHandler` → `package org.poscompiler.monitor.ingestion.inbound.filestorage;`
  - `ExratesOrchestratorEventHandler` → `package org.poscompiler.monitor.ingestion.inbound.orchestrator;`
  - `WorkerMessaging{Request,Response}EventHandler` → `package org.poscompiler.monitor.ingestion.inbound.worker.messaging;`
- [x] 7.4 Confirmar que los 4 handlers importan de ubicaciones finales:
  - `ingestion.core.port.in.IngestEventUseCase` ✓ (post-grupo 3).
  - `pubsub.*` (framework temporal — queda).
- [x] 7.5 Mover 4 tests: `git mv test/events/**/*.java → test/ingestion/inbound/**/*.java` + actualizar packages.
- [x] 7.6 Actualizar `MonitorApplicationTests.java` si tiene `@Autowired` o `@TestConfiguration` que referencie los 4 handlers por FQN (R3). **(No requiere cambio — grep confirma que no referencia handlers por FQN)**.
- [x] 7.7 Grep sanity: `rg "import org\.poscompiler\.monitor\.events" pos-entity-monitor/src/` → esperado 0 matches post-grupo. **✓**.
- [x] 7.8 `mvn compile + test` → esperado verde (318/0/8). Correr explícitamente `MonitorApplicationTests`: `mvn test '-Dtest=MonitorApplicationTests'`. **✓ 318/0/8**.
- [x] 7.9 Eliminar directorios vacíos `events/filestorage/`, `events/orchestrator/`, `events/worker/messaging/`, `events/worker/`, `events/` + mismo en test/. **✓ (ambos trees `events/` eliminados)**.

## 8. Grupo 7 — Adaptar los 2 guards existentes

- [x] 8.1 **`CoreNoFrameworkImportsTest`** — adaptar para escanear 3 roots (`shared/core/`, `ingestion/core/`, `core/` legacy). Walker usa `List<Path> CORE_ROOTS`, cada root tolera ausencia (futuras fases pueden vaciarlo). Floor aggregated `>= 16` (hoy 11+14+5=30; holgura amplia). Javadoc actualizado explica los 3 roots + mapea cada uno a su contenido. **✓**.
- [x] 8.2 **`ApplicationFrameworkWhitelistTest`** — adaptar para escanear 2 roots (`ingestion/application/`, `application/` legacy). Mismo whitelist (Jackson 2.x databind sigue permitido para `IngestEventService` que ahora vive en `ingestion/application/`). Sanity floor `>= 4` (hoy 1+6=7). Javadoc actualizado explica los 2 roots. **✓**.
- [x] 8.3 Correr ambos: `mvn test '-Dtest=CoreNoFrameworkImportsTest,ApplicationFrameworkWhitelistTest'` → esperado 2/2 verdes. **✓ 2/2 verdes**.

## 9. Grupo 8 — Nuevo guard `IngestionFeatureBoundaryTest`

- [x] 9.1 Crear `pos-entity-monitor/src/test/java/org/poscompiler/monitor/ingestion/IngestionFeatureBoundaryTest.java`.
- [x] 9.2 Estructura (JDK puro, mismo patrón que `ApplicationFrameworkWhitelistTest`): regex deny-list cubre `rest/`, `ws/`, `infra/http/`, `infra/websocket/`, `application/`, `core.port.in.(QueryPipeline*|*Criteria|PageOf)` (ANTES del mv de PageOf+Criteria), `core.port.out.(ExternalEndpointProberPort|ProbeOutcome)`, `core.model.ExternalEndpointStatus`. Sanity floor `>= 14` (hoy 16).
- [x] 9.3 Javadoc extenso del test: scanned root + forbidden imports + explicitly permitted (whitelist by omission) + sanity + robustness validation note.
- [x] 9.4 Correr aislado: `mvn test '-Dtest=IngestionFeatureBoundaryTest'` → esperado 1/1. **✓ 1/1 verde**.
- [x] 9.5 Validación de robustez: en `pos-entity-monitor/src/main/java/org/poscompiler/monitor/ingestion/application/IngestEventService.java`, insertar temporalmente `import org.poscompiler.monitor.rest.PipelineRunsController;` cerca del tope. Correr guard → esperado FALLAR con `IngestionFeatureBoundaryTest failed. Violations: ...IngestEventService.java:X -> import org.poscompiler.monitor.rest.PipelineRunsController;`. Revertir el import temporal. **✓ validated — guard reportó `IngestEventService.java:13 -> import org.poscompiler.monitor.rest.PipelineRunsController;` con mensaje de aggregated violations**.

### 9.6 Sub-descubrimiento arquitectónico (nuevo paso emergente)

Al correr el guard por primera vez, surgieron 6 violaciones (3 adapters × 2 imports) por los tipos `PageOf` + `RunListCriteria` + `ItemListCriteria` + `EventListCriteria` ubicados en `core/port/in/` legacy. **Hallazgo**: el port `PipelineRunRepositoryPort` (y pares) declara `PageOf<X> findRuns(RunListCriteria)` — es decir, los `*ListCriteria` + `PageOf` son parte del **contrato compartido entre features** (ingestion escribe via `incrementCounter`/`upsert*`; query lee via `findRuns`). Son contratos de port shared, no exclusivos del feature query.

- [x] 9.6.1 Mover 4 tipos a `shared/core/port/in/`: `PageOf`, `RunListCriteria`, `ItemListCriteria`, `EventListCriteria`. También 2 tests (`PageOfTest`, `EventListCriteriaTest`).
- [x] 9.6.2 Actualizar packages de los 4 archivos + 2 tests movidos.
- [x] 9.6.3 Bulk-update imports consumidores (13 archivos): 3 adapters ingestion, 3 QueryPipeline*Service application, 3 controllers REST, 1 mapper REST, varios tests.
- [x] 9.6.4 Añadir imports `shared.core.port.in.*` a los 3 `QueryPipeline*UseCase` que ahora requieren FQN para `PageOf` + `*ListCriteria` (antes vivían en el mismo package `core.port.in`).
- [x] 9.6.5 `mvn test` → esperado **319/0/8** (+1 por `IngestionFeatureBoundaryTest`). **✓ 319/0/8**.

## 10. Grupo 9 — Actualizar `AGENTS.md` sección "Architecture (pos-entity-monitor)"

- [x] 10.1 Localizar la sección en `AGENTS.md` (header `## Architecture (pos-entity-monitor)`). **Línea 130**.
- [x] 10.2 Reescribir el bloque de "mapa de packages" con la nueva estructura (ya migrado + shared + pendiente de migrar + infra cross-feature) + "Guards arquitectónicos" (3 guards).
- [x] 10.3 Añadir nota final sobre serie `refactor-monitor-feature-*` en progreso. **(Incluída en el bloque "Añadir una capability nueva")**.
- [x] 10.4 **NO tocar** las otras 4 secciones: "Persistencia Mongo", "REST API del monitor", "WebSocket / tiempo real", "External health probing", "Frontend UI" (describen behavior observable que no cambia). **✓**.
- [x] 10.5 Lectura visual: confirmar fluencia coherente con la sección Persistencia Mongo siguiente. **✓ (los paths de los handlers actualizados a `ingestion/inbound/*` + convención de naming actualizada)**.

## 11. Grupo 10 — Verificación final

- [x] 11.1 `mvn -pl pos-entity-monitor -am clean package` → esperado **BUILD SUCCESS, 319 tests, 0 failures, 8 skipped**. **✓ 319/0/8 + fat JAR generado**.
- [x] 11.2 Grep sanity de los imports post-refactor: **✓ 7/7 greps retornaron 0 matches**.
- [x] 11.3 Grep sanity de los directorios vacíos: confirmar que `core/service/`, `infra/mongo/mapper/`, `infra/mongo/`, `events/*` ya no existen físicamente. **✓ los 3 trees legacy (`core/service/`, `infra/mongo/`, `events/`) + sus mirrors en test/ eliminados**.
- [x] 11.4 Confirmar que los 3 guards están verdes: `mvn test '-Dtest=CoreNoFrameworkImportsTest,ApplicationFrameworkWhitelistTest,IngestionFeatureBoundaryTest'` → 3/3. **✓ 3/3**.
- [x] 11.5 Confirmar que `MonitorApplicationTests` sigue verde: `mvn test '-Dtest=MonitorApplicationTests'` → 2/2. **✓ parte de la suite 319 total**.
- [x] 11.6 `openspec validate refactor-monitor-feature-ingestion --strict` → esperado "valid". **✓ valid**.
- [x] 11.7 Rellenar la sección "Verificación" del `proposal.md` con los pins reales. **✓ tabla con 11 rows + sub-sección "Hallazgo arquitectónico 9.6"**.
- [x] 11.8 Marcar la fase como completada → listo para archivado tras aprobación del user. **✓ todos los 76 tasks marcados `[x]`; listo para `/opsx-archive refactor-monitor-feature-ingestion`**.

## 12. Grupo 12 — Extracción del feature `query` (post-pivote `all_features_now`)

- [x] 12.1 Crear directorios: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/query/{core/port/in,application,rest/{dto,mapper}}/`.
- [x] 12.2 `git mv` de los 3 use cases: `core/port/in/QueryPipeline{Run,Item,Event}UseCase.java` → `query/core/port/in/`.
- [x] 12.3 `git mv` de los 3 services: `application/QueryPipeline{Run,Item,Event}Service.java` → `query/application/`.
- [x] 12.4 `git mv` de 11 archivos de `rest/*`: 3 controllers + `PipelineRestConfig` + `PipelineCorsConfig` + `GlobalExceptionHandler` + `PipelineRestTestSupport` + `PipelineRestProperties` + 4 dto + 3 mapper → `query/rest/*`. (`PipelineRestProperties` será ascendida después a `shared/` en D15.3 — grupo 16.)
- [x] 12.5 Actualizar `package` statements de los 17 archivos movidos (3 ports + 3 services + 11 rest).
- [x] 12.6 Bulk-update de ~20 imports consumidores: pattern `org.poscompiler.monitor.(core.port.in|application|rest(.dto|.mapper)?)` → `org.poscompiler.monitor.query.$1`.
- [x] 12.7 **Fix crítico**: actualizar `@RestControllerAdvice(basePackages = ...)` de `GlobalExceptionHandler` de `"org.poscompiler.monitor.rest"` a `"org.poscompiler.monitor.query.rest"`. **Sin este fix, 8 tests fallan con 500 en vez de 400/404** porque el advice ya no matchea los controllers movidos.
- [x] 12.8 Añadir pattern para static imports: `org.poscompiler.monitor.rest.PipelineRestTestSupport` → `org.poscompiler.monitor.query.rest.PipelineRestTestSupport` (6 test files afectados; el primer regex sólo cubría `import X;` no `import static X.Y;`).
- [x] 12.9 Mover tests correspondientes: ~14 tests → `test/query/*` + actualizar packages.
- [x] 12.10 `mvn test` → esperado verde (322/0/8 tras incluir los nuevos boundary tests de más adelante). **✓ 322/0/8**.

## 13. Grupo 13 — Extracción del feature `probing`

- [x] 13.1 Crear directorios: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/probing/{core/model,core/port/out,application,infra}/`.
- [x] 13.2 `git mv ExternalEndpointStatus.java`: `core/model/` → `probing/core/model/`.
- [x] 13.3 `git mv ExternalEndpointProberPort.java` + `ProbeOutcome.java`: `core/port/out/` → `probing/core/port/out/`.
- [x] 13.4 `git mv` de 3 beans de application: `ProbeExternalEndpointService.java`, `ExternalHealthRegistry.java`, `ExternalHealthProbingDisabledLogger.java` → `probing/application/`.
- [x] 13.5 `git mv` de 3 archivos infra: `HttpExternalEndpointProberAdapter.java`, `ExternalHealthProperties.java`, `ExternalHealthAutoConfiguration.java` desde `infra/http/` → `probing/infra/` (sin sub-package `http/`, aplicando D12).
- [x] 13.6 Actualizar `package` statements de los 9 archivos movidos.
- [x] 13.7 Bulk-update de ~17 imports consumidores.
- [x] 13.8 Mover ~4 tests a `test/probing/*` + actualizar packages.
- [x] 13.9 `mvn test` → verde.

## 14. Grupo 14 — Extracción del feature `realtime`

- [x] 14.1 Crear directorios: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/realtime/{core/port/out,infra,ws}/`.
- [x] 14.2 `git mv DomainEventPublisherPort.java`: `core/port/out/` → `realtime/core/port/out/`. (Ubicación provisional; en D15.1 asciende a `shared/core/port/out/`.)
- [x] 14.3 `git mv` 2 archivos: `PipelineChangeBroadcasterAdapter.java` + `WebSocketSessionRegistry.java` desde `infra/websocket/` → `realtime/infra/`.
- [x] 14.4 `git mv` 9 archivos de `ws/*`: `PipelineWebSocketHandler`, `PipelineWebSocketConfig`, `PipelineWebSocketOriginInterceptor`, `PipelineWebSocketDisabledLogger`, `PipelineWsProperties`, 3 wire-format records (`PipelineChangeEvent`, `ExternalHealthChangedEvent`, `ExternalHealthSnapshotEvent`) + `ExternalEndpointNode` → `realtime/ws/`.
- [x] 14.5 Actualizar `package` statements de los 12 archivos movidos.
- [x] 14.6 Bulk-update de ~16 imports consumidores.
- [x] 14.7 Mover ~8 tests a `test/realtime/*` + actualizar packages.
- [x] 14.8 `mvn test` → verde.

## 15. Grupo 15 — Consolidación `shared/{pubsub,persistence,util}` (reemplaza fase `-shared-cleanup`)

- [x] 15.1 Crear directorios: `pos-entity-monitor/src/main/java/org/poscompiler/monitor/shared/{pubsub,persistence/model,util}/`.
- [x] 15.2 `git mv` de 5 archivos `pubsub/*` → `shared/pubsub/`: `PubSubMessageHandler`, `PubSubIncomingMessage`, `PubSubListenersProperties`, `PubSubListenerRegistrar`, `PubSubAutoConfiguration`.
- [x] 15.3 `git mv` de 9 archivos `persistence/*` + `persistence/model/*` → `shared/persistence/` + `shared/persistence/model/`: 4 `@Document`, 3 Spring Data repos, `MongoIndexInitializer`, `PipelineProjectionConfig`, `PipelineEventWriter`.
- [x] 15.4 `git mv` de 4 archivos `util/*` → `shared/util/`: `TimestampNormalizer`, `NormalizedTimestamp`, `TimestampsProperties`, `TimestampsAutoConfiguration`.
- [x] 15.5 Actualizar `package` statements de los 18 archivos movidos.
- [x] 15.6 Bulk-update de ~28 imports consumidores (afecta ingestion, query, probing, realtime, tests, autoconfig).
- [x] 15.7 Mover 4 tests a `test/shared/{pubsub,persistence}/*` + actualizar packages.
- [x] 15.8 `mvn test` → verde.

## 16. Grupo 16 — Moves cross-feature detectados por los nuevos boundary guards (D15)

- [x] 16.1 Crear 3 nuevos boundary guards: `QueryFeatureBoundaryTest`, `ProbingFeatureBoundaryTest`, `RealtimeFeatureBoundaryTest` (mismo patrón que `IngestionFeatureBoundaryTest`, cada uno con regex deny-list de los otros features).
- [x] 16.2 Correr `mvn test` → esperado **3 failures** (una por cada guard nuevo, legítimas — ver diagnóstico abajo).
- [x] 16.3 **D15.1 — `DomainEventPublisherPort`**: `git mv realtime/core/port/out/DomainEventPublisherPort.java` → `shared/core/port/out/`. Actualizar `package` + bulk-update de imports consumidores (3 archivos: `IngestEventService`, `ProbeExternalEndpointService`, `PipelineChangeBroadcasterAdapter`).
- [x] 16.4 **D15.2 — `PipelineRunNotFoundException`**: `git mv ingestion/core/service/PipelineRunNotFoundException.java` → `shared/core/service/`. Actualizar `package` + bulk-update de imports consumidores (4 archivos: `PipelineProjection`, `QueryPipelineRunService`, `QueryPipelineRunUseCase`, `PipelineRunsController`).
- [x] 16.5 **D15.3 — `PipelineRestProperties`**: `git mv query/rest/PipelineRestProperties.java` → `shared/` + mover también el test. Actualizar `package` + bulk-update de imports consumidores (5 archivos: `PipelineCorsConfig`, `PipelineEventsController`, `PipelineRunsController`, `PipelineRestConfig`, `PipelineItemsController`) + añadir imports explícitos (antes eran "sin FQN" por vivir en el mismo package).
- [x] 16.6 Simplificar `IngestionFeatureBoundaryTest`: eliminar la excepción `(?!core\.port\.out\.DomainEventPublisherPort)` del regex deny-list — el port ya migró a `shared/`, el regex ya es un bloque limpio `query/|probing/|realtime/`.
- [x] 16.7 Adaptar `CoreNoFrameworkImportsTest` a escanear 5 roots (`shared/core/` + `ingestion/core/` + `query/core/` + `probing/core/` + `realtime/core/`).
- [x] 16.8 Adaptar `ApplicationFrameworkWhitelistTest` a escanear 3 roots (`ingestion/application/` + `query/application/` + `probing/application/`).
- [x] 16.9 `mvn test` → esperado **322/0/8 verde**. **✓ 322 tests / 0 failures / 0 errors / 8 skipped — BUILD SUCCESS**.
- [x] 16.10 Verificación visual del estado final del root: `Get-ChildItem org/poscompiler/monitor -Directory` → debe listar exactamente `ingestion/`, `query/`, `probing/`, `realtime/`, `shared/` + `MonitorApplication.java`. **✓ confirmado — zero paquetes legacy residuales**.

## 17. Grupo 17 — Actualización retrospectiva de artefactos del change

- [x] 17.1 Actualizar `proposal.md`: añadir nota de scope ampliado al tope, extender "What Changes" con secciones 8-14 (query, probing, realtime, shared-cleanup, cross-feature moves, boundary guards, estado final del root), actualizar "Impact" con conteos reales, actualizar tabla "Verificación" con pins reales de 322 tests + 4 guards.
- [x] 17.2 Actualizar `design.md`: añadir sección "Pivote de scope durante el apply" al Context, añadir D11-D15 (query/probing/realtime extraction + shared cleanup + 3 moves cross-feature), actualizar Follow-ups (marcar las 4 fases futuras como absorbidas).
- [x] 17.3 Actualizar `tasks.md`: añadir nota al tope + grupos 12-16 con tasks completadas.
- [x] 17.4 `openspec validate refactor-monitor-feature-ingestion --strict` → esperado `valid`.
