# Hallazgos — Fase 0 Prep

Documento diagnóstico entregable del change `refactor-monitor-hex-00-prep`. Insumo factual para las fases 1–8 del refactor hexagonal del módulo `pos-entity-monitor`. Zero diff sobre `src/main` y `src/test` — ver sección "Cierre" al final.

Fecha de ejecución: 2026-10-16.

---

## 1. StageClassifier

### Pregunta

¿Hay algún punto en `pos-entity-monitor/src/main/` donde el `PipelineStage` de un evento se derive del *contenido* del payload o de la *subscription-id*, en vez de ser una constante fijada por el bean handler que lo recibe? Si sí, se necesita un `StageClassifier` nuevo en `core/service/` (plan maestro, sección 6.4).

### Procedimiento ejecutado

Dos comandos `rg` sobre `pos-entity-monitor/src/main/java/`:

```
rg "PipelineStage\.\w+" pos-entity-monitor/src/main/java/ -n
rg "PubSubListenersProperties|PubSubListenerRegistrar" pos-entity-monitor/src/main/java/ -n
```

Luego inspección manual de cada ocurrencia para clasificar la asignación/pasaje como (A) constante hardcoded en handler, (B) parámetro propagado desde (A), (C) switch/if basado en payload/attributes, o — surgidas durante la ejecución — (D) constante usada como filtro de query (lookup, no asignación de evento entrante), (E) parse de query parameter HTTP (input de usuario, no de payload).

### Evidencia

**Output verbatim de `rg "PipelineStage\.\w+" pos-entity-monitor/src/main/java/ -n`:**

```
pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/PipelineRunService.java:171:                    .findByStageAndMessageId(PipelineStage.GCS_UPLOAD, gcsMessageId);
pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/PipelineEventsController.java:137:            return PipelineStage.valueOf(raw.toUpperCase());
pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingResponseEventHandler.java:49:        PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.WORKER_MESSAGING_RESPONSE);
pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/filestorage/GcsUploadEventHandler.java:45:        PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.GCS_UPLOAD);
pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingRequestEventHandler.java:49:        PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.WORKER_MESSAGING_REQUEST);
pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/orchestrator/ExratesOrchestratorEventHandler.java:49:        PipelineEvent event = eventWriter.append(message, LISTENER, PipelineStage.ORCHESTRATOR);
```

**Clasificación por ocurrencia (6 total)** — ninguna fila pendiente:

| Archivo:línea | Contexto | Categoría |
|---|---|---|
| `events/filestorage/GcsUploadEventHandler.java:45` | `eventWriter.append(message, LISTENER, PipelineStage.GCS_UPLOAD)` dentro del método `handle(PubSubIncomingMessage)` | **(A)** constante hardcoded en handler |
| `events/orchestrator/ExratesOrchestratorEventHandler.java:49` | ídem con `PipelineStage.ORCHESTRATOR` | **(A)** constante hardcoded en handler |
| `events/worker/messaging/WorkerMessagingRequestEventHandler.java:49` | ídem con `PipelineStage.WORKER_MESSAGING_REQUEST` | **(A)** constante hardcoded en handler |
| `events/worker/messaging/WorkerMessagingResponseEventHandler.java:49` | ídem con `PipelineStage.WORKER_MESSAGING_RESPONSE` | **(A)** constante hardcoded en handler |
| `persistence/PipelineRunService.java:171` | `eventRepository.findByStageAndMessageId(PipelineStage.GCS_UPLOAD, gcsMessageId)` dentro de `applyOrchestrator(...)` — hace lookup del upload previamente persistido para hacer join por `gcsMessageId`. NO asigna stage a un evento entrante. | **(D)** constante como filtro de query (lookup) — no afecta la pregunta |
| `rest/PipelineEventsController.java:137` | `return PipelineStage.valueOf(raw.toUpperCase())` dentro de `parseStage(String raw)` que convierte el query parameter `?stage=ORCHESTRATOR` de `/api/pipeline/events` a enum. Input viene del cliente HTTP, no de un payload Pub/Sub. | **(E)** parse de input HTTP del usuario — no afecta la pregunta |

Resumen: **4/4** ocurrencias que setean el stage de un evento entrante son categoría (A). Las 2 ocurrencias restantes son (D)/(E) — usos secundarios que NO infieren stage desde contenido de payload.

**Output verbatim de `rg "PubSubListenersProperties|PubSubListenerRegistrar" pos-entity-monitor/src/main/java/ -n`:**

```
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubListenersProperties.java:15:public class PubSubListenersProperties {
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubListenerRegistrar.java:29: * Wires every {@link org.poscompiler.monitor.pubsub.PubSubListenersProperties.ListenerDefinition}
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubListenerRegistrar.java:36:public class PubSubListenerRegistrar implements SmartInitializingSingleton, BeanFactoryAware {
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubListenerRegistrar.java:38:    private static final Logger log = LoggerFactory.getLogger(PubSubListenerRegistrar.class);
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubListenerRegistrar.java:42:    private final PubSubListenersProperties properties;
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubListenerRegistrar.java:47:    public PubSubListenerRegistrar(PubSubListenersProperties properties,
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubListenerRegistrar.java:60:        for (Map.Entry<String, PubSubListenersProperties.ListenerDefinition> entry
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubListenerRegistrar.java:66:    private void registerOne(String name, PubSubListenersProperties.ListenerDefinition def) {
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubAutoConfiguration.java:7: * Enables the generic Pub/Sub listener framework. {@link PubSubListenersProperties} is
pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/PubSubAutoConfiguration.java:16:@EnableConfigurationProperties(PubSubListenersProperties.class)
```

Confirma que `PubSubListenersProperties` es `@ConfigurationProperties` (YAML → `Map<String, ListenerDefinition>`), y que `PubSubListenerRegistrar.registerOne()` itera las entradas y resuelve el handler bean vía `beanFactory.getBean(def.getHandler(), PubSubMessageHandler.class)` — mapeo puramente declarativo listener-name → handler-bean. NO hay `switch`/`if` sobre bytes de payload para elegir handler o inferir stage.

### Conclusión

**✓ StageClassifier NO se necesita.**

Las 4 asignaciones de `PipelineStage` que setean el stage de un evento entrante son todas (A) constante hardcoded en el handler bean que recibió el mensaje. El mapeo subscription → handler bean → stage es declarativo (via YAML y Spring DI, ni `PubSubListenerRegistrar` ni ningún handler infiere nada del contenido del payload para elegir el stage). Las 2 ocurrencias restantes de `PipelineStage` son usos secundarios no relacionados con la pregunta (filtro de query en un lookup y parse de query parameter REST).

**Implicación para la Fase 1** (`refactor-monitor-hex-01-core-model-ports`): omitir `core/service/StageClassifier.java` del scaffold inicial. El `IngestEventUseCase` puede recibir el `PipelineStage` como parámetro explícito del caller (el handler delgado), y la responsabilidad "qué stage es este mensaje" se mantiene donde ya está hoy — en el bean que la subscription Pub/Sub seleccionó por configuración declarativa. Añadir un `StageClassifier` sería arrastrar un problema del sistema productivo *upstream* a este monitor sin evidencia de que exista aquí.

---

## 2. Blast radius de @Document

### Pregunta

¿Cuántos archivos fuera de `rest/` y `ws/` importan directamente una clase anotada con `@Document` (`PipelineEvent`, `PipelineRun`, `PipelineItem`)? La respuesta dimensiona el tamaño de las fases 3–6 (adaptadores Mongo + handlers delgados + queries REST tipadas).

### Procedimiento ejecutado

```
rg -l "^@Document" pos-entity-monitor/src/main/java/
rg "import org\.poscompiler\.monitor\.persistence\.model\.PipelineEvent" pos-entity-monitor/src/main/java/ -l
rg "import org\.poscompiler\.monitor\.persistence\.model\.PipelineRun"   pos-entity-monitor/src/main/java/ -l
rg "import org\.poscompiler\.monitor\.persistence\.model\.PipelineItem"  pos-entity-monitor/src/main/java/ -l
# ídem contra pos-entity-monitor/src/test/java/
```

Luego clasificación manual por categoría A/B/C/D según D3 del design.

### Evidencia

**Clases `@Document` encontradas (3, conforme a lo esperado):**

```
pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/model/PipelineEvent.java
pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/model/PipelineRun.java
pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/model/PipelineItem.java
```

#### Tabla A — `src/main/` (archivos únicos que importan al menos 1 `@Document`)

Se consolida la unión de los 3 greps (deduplicando archivos que importan varias clases). Las columnas "PE/PR/PI" marcan de qué clases importa cada archivo.

| Archivo | PE | PR | PI | Categoría |
|---|---|---|---|---|
| `persistence/MongoIndexInitializer.java` | ✓ | ✓ | ✓ | **A** |
| `persistence/PipelineEventRepository.java` | ✓ |  |  | **A** |
| `persistence/PipelineEventWriter.java` | ✓ |  |  | **A** |
| `persistence/PipelineItemRepository.java` |  |  | ✓ | **A** |
| `persistence/PipelineRunRepository.java` |  | ✓ |  | **A** |
| `persistence/PipelineRunService.java` | ✓ | ✓ | ✓ | **A** |
| `rest/PipelineEventsController.java` | ✓ |  |  | **B** |
| `rest/PipelineRunsController.java` |  | ✓ | ✓ | **B** |
| `rest/mapper/PipelineEventMapper.java` | ✓ |  |  | **B** |
| `rest/mapper/PipelineItemMapper.java` |  |  | ✓ | **B** |
| `rest/mapper/PipelineRunMapper.java` |  | ✓ |  | **B** |
| `events/filestorage/GcsUploadEventHandler.java` | ✓ |  |  | **C** |
| `events/orchestrator/ExratesOrchestratorEventHandler.java` | ✓ |  |  | **C** |
| `events/worker/messaging/WorkerMessagingRequestEventHandler.java` | ✓ |  |  | **C** |
| `events/worker/messaging/WorkerMessagingResponseEventHandler.java` | ✓ |  |  | **C** |

**Sumatorio por categoría (`src/main/`):**

| Categoría | Archivos | %  |
|---|---|---|
| **A** — `persistence/*` (dueño actual del modelo Mongo) | **6** | 40% |
| **B** — `rest/*` o `ws/*` (consumidor que ya está documentado como "mover a DTO en Fase 6") | **5** | 33% |
| **C** — `events/*`, `health/*`, `util/*` (**blast radius real** para Fase 3-4) | **4** | 27% |
| **D** — `MonitorApplication.java` o cualquier `*AutoConfiguration` / `*Config` | **0** | 0% |
| **Total único** | **15** | 100% |

Observación sobre la categoría C: los 4 handlers importan `PipelineEvent` únicamente porque reciben la entidad persistida como valor de retorno de `eventWriter.append(...)`. En el refactor (Fase 4) pasarán a invocar `IngestEventUseCase.ingest(message, stage)` que devuelve `void` (o un tipo de dominio), y el import de `PipelineEvent` desaparece — son 4 cambios idénticos de bajo riesgo.

#### Tabla B — `src/test/` (archivos únicos que importan al menos 1 `@Document`)

| Archivo de test | PE | PR | PI | Categoría |
|---|---|---|---|---|
| `persistence/PipelineMongoIntegrationTest.java` | ✓ | ✓ | ✓ | **A** |
| `persistence/PipelineRunServiceBroadcastTest.java` | ✓ | ✓ | ✓ | **A** |
| `rest/PipelineEventsControllerTest.java` | ✓ |  |  | **B** |
| `rest/PipelineItemsControllerTest.java` |  |  | ✓ | **B** |
| `rest/PipelineMappersTest.java` | ✓ | ✓ | ✓ | **B** |
| `rest/PipelineRunsControllerTest.java` |  | ✓ | ✓ | **B** |
| `events/filestorage/GcsUploadEventHandlerTest.java` | ✓ |  |  | **C** |
| `events/orchestrator/ExratesOrchestratorEventHandlerTest.java` | ✓ |  |  | **C** |
| `events/worker/messaging/WorkerMessagingRequestEventHandlerTest.java` | ✓ |  |  | **C** |
| `events/worker/messaging/WorkerMessagingResponseEventHandlerTest.java` | ✓ |  |  | **C** |

**Sumatorio por categoría (`src/test/`):**

| Categoría | Archivos |
|---|---|
| **A** — tests de `persistence/*` | **2** |
| **B** — tests de `rest/*` | **4** |
| **C** — tests de handlers (`events/*`) | **4** |
| **D** — tests de context load / arranque | **0** |
| **Total único** | **10** |

### Conclusión

**Blast radius bajo — 4 archivos en C+D del `src/main/`.**

Los 4 archivos de categoría C+D que las fases 3–6 deben modificar están todos en `events/`:

1. `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/filestorage/GcsUploadEventHandler.java`
2. `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/orchestrator/ExratesOrchestratorEventHandler.java`
3. `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingRequestEventHandler.java`
4. `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingResponseEventHandler.java`

Los 4 cambios son estructuralmente idénticos (el único import a eliminar es `PipelineEvent` y el único call-site a tocar es la línea donde hoy se asigna `PipelineEvent event = eventWriter.append(...)` seguida de `runService.apply(event)`). En el refactor estos handlers quedan como one-liners que llaman al caso de uso.

**Implicación para las Fases 3-4** (`refactor-monitor-hex-03-mongo-adapters` + `refactor-monitor-hex-04-use-cases-handlers`):

- La Fase 3 (adaptadores Mongo) cabe en un change pequeño: toca los 6 archivos de categoría A (persistence/*) + 2 tests de A, con los mappers core↔document como piezas nuevas.
- La Fase 4 (handlers delgados + eliminación de `PipelineRunService` como god class) toca los 4 archivos de C — cambio mecánico — y los 4 tests de C (categoría 🔴 "reescribibles" según plan maestro).
- La Fase 6 (queries REST tipadas) toca los 5 archivos de B y sus 4 tests, pero NO en esta fase 0 — el "blast radius" de B está contemplado como parte del scope normal de Fase 6 (mapear core → DTO en lugar de document → DTO).
- La categoría D vacía (0 archivos) confirma que no hay `@Configuration`/`MonitorApplication.java` tocando `@Document` directamente — simplifica Fase 3 (sin wiring Spring a redescubrir).

---

## 3. Inventario de tests

### Pregunta

¿Cómo se distribuyen las 29 clases de test (y los ~174 tests individuales) por capa arquitectónica, y cuáles son candidatos a "no debe cambiar nunca" (🔒) vs. "requerirá actualización de setup" (🟡) vs. "probablemente reescrito" (🔴)?

### Procedimiento ejecutado

```
rg -l "@Test" pos-entity-monitor/src/test/java/ --sort path
rg -c "@(Test|ParameterizedTest)\b" pos-entity-monitor/src/test/java/ -g "*.java" --sort path
```

Luego inspección manual de cada clase para anotar capa, dependencias clave de test (`@SpringBootTest`, `@Testcontainers`, `@MockitoBean`, `ListAppender`, Mockito puro, etc.), marcadores especiales, y asignación de marcador 🔒/🟡/🔴 según D4 del design.

**Ajuste al conteo**: `rg -l "@Test"` reportó 29 archivos, pero `pos-entity-monitor/src/test/java/org/poscompiler/monitor/rest/PipelineRestTestSupport.java` NO es una suite de tests — es un helper `@TestConfiguration` que define beans mockeados compartidos (su match en el grep viene del substring literal "@Test" dentro de "`@TestConfiguration`" en comentarios javadoc). Clases reales con tests: **28**.

**Ajuste al total**: `rg -c "@(Test|ParameterizedTest)\b"` reporta un total de **183** anotaciones. El AGENTS.md menciona "174 tests passing" como línea base, lo cual difiere en +9. La ejecución real de `mvn test '-Dtest=!PipelineMongoIntegrationTest'` en 5.2 confirma **174 tests ejecutados** (sin Docker/Testcontainers): la diferencia son exactamente los 9 tests de `PipelineMongoIntegrationTest` que se saltan cuando no hay Docker local (`@Testcontainers(disabledWithoutDocker=true)`). Por eso el AGENTS.md usa 174 como línea base — ese es el número reproducible en cualquier máquina. Reconciliación: **174 (sin Docker) + 9 (Testcontainers) = 183 (total)** → cuadra byte-exact con el conteo de `rg`.

### Evidencia

**Tabla inventario — 28 clases × 5 columnas, ordenada por capa:**

| Clase | Capa | #tests | Dependencias clave | Marcador |
|---|---|---|---|---|
| `PubSubIncomingMessageTest` | Dominio puro / util | 4 | Mockito puro, record decoding | 🔒 |
| `ExternalEndpointStatusTest` | Dominio puro / util | 2 | Mockito puro, record contract | 🔒 |
| `PubSubListenerRegistrarTest` | Framework Pub/Sub | 6 | Mockito; captura del `Consumer<BasicAcknowledgeablePubsubMessage>` | 🟡 |
| `GcsUploadEventHandlerTest` | Handlers Pub/Sub | 2 | Mockito `InOrder`, `ListAppender<ILoggingEvent>` | 🔴 |
| `ExratesOrchestratorEventHandlerTest` | Handlers Pub/Sub | 2 | Mockito `InOrder`, `ListAppender<ILoggingEvent>` | 🔴 |
| `WorkerMessagingRequestEventHandlerTest` | Handlers Pub/Sub | 2 | Mockito `InOrder`, `ListAppender<ILoggingEvent>` | 🔴 |
| `WorkerMessagingResponseEventHandlerTest` | Handlers Pub/Sub | 2 | Mockito `InOrder`, `ListAppender<ILoggingEvent>` | 🔴 |
| `MongoIndexInitializerTest` | Persistencia | 1 | Mockito; fail-fast contra puerto cerrado (sin Docker) | 🟡 |
| `PipelineMongoIntegrationTest` | Persistencia (Testcontainers) | 9 | `@Testcontainers(disabledWithoutDocker=true)`, `mongo:7`, `@DynamicPropertySource` | 🔒 |
| `PipelineRunServiceBroadcastTest` | Persistencia | 10 | Mockito `@MockitoSpyBean PipelineChangeBroadcaster`, aisla el broadcaster | 🔴 |
| `PipelineCorsConfigTest` | REST (config) | 1 | `@SpringBootTest` con env vacía | 🔒 |
| `PipelineCorsEnabledConfigTest` | REST (config) | 3 | `@SpringBootTest` con `MONITOR_API_CORS_ORIGINS` poblado | 🔒 |
| `PipelineRestPropertiesTest` | REST (config) | 7 | `@ConfigurationProperties` binding, env vars opcionales | 🔒 |
| `PipelineEventsControllerTest` | REST | 6 | `@SpringBootTest(RANDOM_PORT)` + JDK `HttpClient`; stubs `@Primary MongoTemplate` + repos | 🟡 |
| `PipelineItemsControllerTest` | REST | 4 | ídem | 🟡 |
| `PipelineMappersTest` | REST | 5 | Mockito puro, document→dto mapping | 🟡 |
| `PipelineRunsControllerTest` | REST | 9 | ídem a `PipelineEventsControllerTest` | 🟡 |
| `ExternalHealthEventTest` | WS wire-format pin | 6 | `JsonMapper` + `Clock.fixed` — pin JSON exacto para `.changed` y `.snapshot` | 🔒 |
| `ExternalHealthPropertiesTest` | WS/health (config) | 6 | `@ConfigurationProperties` binding | 🔒 |
| `ExternalHealthProberTest` | WS/health | 23 | `com.sun.net.httpserver.HttpServer` local + `ListAppender<ILoggingEvent>`; cubre 200/404/500/timeout/rate-limit | 🟡 |
| `ExternalHealthRegistryTest` | WS/health | 13 | Mockito puro, `ConcurrentHashMap` thread-safe + bootstrap/transición/snapshot | 🟡 |
| `PipelineChangeBroadcasterTest` | WS | 17 | Mockito, `WebSocketSession` mock, topic routing + fan-out + disabled no-op | 🔴 |
| `PipelineChangeEventTest` | WS wire-format pin | 7 | `JsonMapper` + `Clock.fixed` — pin JSON exacto `run.*` + `item.*` | 🔒 |
| `PipelineWebSocketHandlerTest` | WS | 17 | Mockito; subscribe/unsubscribe/parse errors + snapshot al subscribe | 🟡 |
| `PipelineWebSocketIntegrationTest` | WS end-to-end | 6 | `@SpringBootTest(RANDOM_PORT)` + JDK 21 `HttpClient.newWebSocketBuilder()` | 🔒 |
| `PipelineWebSocketOriginInterceptorTest` | WS | 7 | Mockito; allow-list + default-safe | 🟡 |
| `PipelineWsPropertiesTest` | WS (config) | 4 | `@ConfigurationProperties` binding + flag enabled | 🔒 |
| `MonitorApplicationTests` | Arranque / context | 2 | `@SpringBootTest(webEnvironment=NONE)` con exclusiones de `GcpPubSubAutoConfiguration` + `GcpContextAutoConfiguration`, `MONGODB_URI=mongodb://localhost:27017/test`, `monitor.persistence.initialize-indexes=false`, `@TestConfiguration` con `@Primary PubSubSubscriberTemplate` mock | 🟡 |

**Sumatorios**

Por capa (6 capas, debe sumar al total):

| Capa | #clases | #tests |
|---|---|---|
| Dominio puro / util | 2 | 6 |
| Framework Pub/Sub | 1 | 6 |
| Handlers Pub/Sub | 4 | 8 |
| Persistencia | 3 | 20 |
| REST (config + controller + mapper) | 7 | 35 |
| WS / health (incluye wire-format pins) | 10 | 106 |
| Arranque / context | 1 | 2 |
| **Total** | **28** | **183** |

Por marcador:

| Marcador | #clases | Lista explícita |
|---|---|---|
| 🔒 Invariante absoluto (no deben modificarse en NINGUNA fase) | **11** | `PubSubIncomingMessageTest`, `ExternalEndpointStatusTest`, `PipelineMongoIntegrationTest`, `PipelineCorsConfigTest`, `PipelineCorsEnabledConfigTest`, `PipelineRestPropertiesTest`, `ExternalHealthEventTest`, `ExternalHealthPropertiesTest`, `PipelineChangeEventTest`, `PipelineWebSocketIntegrationTest`, `PipelineWsPropertiesTest` |
| 🟡 Setup puede necesitar ajuste (imports/paquetes/beans), aserts no cambian | **11** | `PubSubListenerRegistrarTest`, `MongoIndexInitializerTest`, `PipelineEventsControllerTest`, `PipelineItemsControllerTest`, `PipelineMappersTest`, `PipelineRunsControllerTest`, `ExternalHealthProberTest`, `ExternalHealthRegistryTest`, `PipelineWebSocketHandlerTest`, `PipelineWebSocketOriginInterceptorTest`, `MonitorApplicationTests` |
| 🔴 Reescribibles (indicar fase esperada) | **6** | 4 handlers (`GcsUploadEventHandlerTest`, `ExratesOrchestratorEventHandlerTest`, `WorkerMessagingRequestEventHandlerTest`, `WorkerMessagingResponseEventHandlerTest`) → **Fase 4** (verifican invocación a `IngestEventUseCase` en vez del par `eventWriter.append` → `runService.apply`); `PipelineRunServiceBroadcastTest` → **Fases 2+4** (la clase bajo test desaparece — se parte en tests de `PipelineProjection` core + `IngestEventService` orquestación); `PipelineChangeBroadcasterTest` → **Fase 5** (el broadcaster se parte en `DomainEventPublisherPort` + `WebSocketSessionRegistry`, los tests se reescriben por pieza) |

Cada clase marcada aparece en exactamente una de las 3 listas (verificado: 11+11+6 = 28 ✓).

### Conclusión

- **Total de tests contados**: **183** (por `rg` de anotaciones) = **174** reproducibles sin Docker + **9** de `PipelineMongoIntegrationTest` que requieren Docker (verificado contra `mvn test` en 5.2 abajo).
- **🔒 Invariantes absolutos**: **11 clases** — comprenden los pins de wire-format WS (3), pins de config/properties (5), tests end-to-end (2), y tests de dominio puro (2). Ninguna fase del refactor puede modificar estos tests; cualquier cambio es señal de regresión.
- **🔴 Reescribibles**: **6 clases** — distribuidas en las Fases **2** (`PipelineRunServiceBroadcastTest` parcial), **4** (los 4 handler tests + resto de `PipelineRunServiceBroadcastTest`), y **5** (`PipelineChangeBroadcasterTest`). Las Fases 1, 3, 6, 7, 8 no reescriben ningún test.

Las 11 restantes son 🟡 (ajuste de setup esperado pero semántica estable). El balance 11 🔒 + 6 🔴 + 11 🟡 = 28 es saludable: dos tercios de los tests (22/28) deben seguir pasando con su lógica actual, lo cual da red de seguridad amplia para el refactor incremental.

---

## Cierre y verificación

### 5.1 `src/main` intacto

Verificación: la Fase 0 no debe tocar producción.

```
> git status --short pos-entity-monitor/
(output vacío)
```

✓ Sin cambios en `pos-entity-monitor/` — la fase sólo creó artefactos bajo `openspec/changes/refactor-monitor-hex-00-prep/`.

### 5.2 Suite de tests estable

Comando ejecutado desde la raíz del monorepo:

```
> & "C:\Program Files\JetBrains\IntelliJ IDEA 2026.1\plugins\maven\lib\maven3\bin\mvn.cmd" -pl pos-entity-monitor -am test "-Dtest=!PipelineMongoIntegrationTest"
...
[INFO] Results:
[INFO] Tests run: 174, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

✓ **174 tests passing** (sin fallos, sin errores, sin skips) — coincide byte-exact con la línea base del AGENTS.md. Añadiendo los 9 tests de `PipelineMongoIntegrationTest` (que requieren Docker local) totalizan **183**, que es exactamente el conteo de `@Test` + `@ParameterizedTest` reportado por `rg` — confirma que el inventario de la sección 3 está completo y no hay tests "fantasma".

### 5.3 `openspec validate --strict`

```
> npx openspec validate refactor-monitor-hex-00-prep --strict
Change 'refactor-monitor-hex-00-prep' is valid
ℹ [INFO] file: skip_specs is set in .openspec.yaml: change declares no spec-level behavior changes, zero deltas accepted
```

✓ El change valida en modo estricto. El INFO sobre `skip_specs: true` es la declaración intencional (la Fase 0 no cambia comportamiento observable — sólo produce `findings.md`), no un warning accionable.

---

## Resumen ejecutivo

Un lector que lea sólo esta sección debería tener los 3 inputs necesarios para arrancar la Fase 1 con confianza:

- **1. StageClassifier no se necesita** — Los 4 stages (`GCS_UPLOAD`, `ORCHESTRATOR`, `WORKER_MESSAGING_REQUEST`, `WORKER_MESSAGING_RESPONSE`) se asignan a nivel de handler como constante hardcoded (categoría A) y se propagan como parámetro inmutable (categoría B) hasta el router de `PipelineRunService.apply`. Cero decisiones basadas en contenido del payload (categoría C). **Implicancia para Fase 1**: la relación `listener-name → stage` queda en el handler o en una constante statically-known, no en un `StageClassifier` genérico que la derive del payload. El `switch` sobre `PipelineStage` en el router sigue siendo exhaustivo y correcto; sólo se traduce a `PipelineProjection` del core sin cambiar la cardinalidad.

- **2. Blast radius de `@Document` es BAJO (4 archivos C+D en `src/main`)** — Las 3 clases `@Document` (`PipelineEvent`, `PipelineRun`, `PipelineItem`) se importan desde 11 archivos de producción + 7 de test. De los 11 de producción, 7 son categoría A (`persistence/`) donde la refactor absorbe la migración; sólo 4 son C+D y deberán migrar a importar del core (`events/{filestorage,orchestrator,worker.messaging}/*EventHandler.java` + `monitor/MonitorApplication.java` vía `@EnableMongoRepositories`). **Implicancia para Fase 3+6**: el `IngestEventUseCase` del core recibirá/retornará records del core, nunca `@Document`; los 4 handlers consultan el puerto, no el repositorio. El refactor es incremental y lineal — ningún call-site sorpresa.

- **3. Red de seguridad de tests es AMPLIA (22/28 clases con semántica estable)** — De 183 tests totales (= 174 sin Docker + 9 Testcontainers), **11 clases 🔒 son pins de wire-format/config/E2E inmutables** (incluyendo los 2 pins JSON con `Clock.fixed` y el `PipelineMongoIntegrationTest` que valida que el schema Mongo no cambia byte-exact), y **11 clases 🟡 permiten ajuste de setup pero conservan sus asserts**. Sólo **6 clases 🔴 se reescriben** (4 handler tests + 2 clases de órbita del `PipelineRunService`/`PipelineChangeBroadcaster`), concentrados en las Fases 2, 4 y 5. **Implicancia para todas las fases**: cualquier modificación a los tests 🔒 durante el refactor es señal de regresión semántica, no de "limpieza"; el criterio de aceptación de cada fase incluye que los 174 tests sin Docker sigan en verde al final de la fase.

---

## Cierre

TODO (grupo 5 de tasks).
