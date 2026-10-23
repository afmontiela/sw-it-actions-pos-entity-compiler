# Design

## Contexto

Esta fase cierra el **borde entrante** del hexágono. Tras Fase 3 el flujo pre-Fase-4 es:

```
Pub/Sub subscription
    → PubSubListenerRegistrar (framework)
    → <handler bean concreto> (4x, cada uno con log + append + apply)
        → PipelineEventWriter.append(message, listener, stage) → persistence.model.PipelineEvent (deprecated facade)
            → PipelineEventRepositoryPort.append(coreEvent)              [Fase 3]
        → PipelineRunService.apply(persistenceEvent)                     [Fase 3 adapter en persistence/]
            → eventDocumentMapper.toCore(persistenceEvent)              [convierte doc → core]
            → switch(stage) → 4 ramas usando los 3 puertos out          [Fase 3]
            → broadcaster.* (write-then-notify)                         [Fase 3]
```

El flujo tiene dos cuñas transicionales (el facade `PipelineEventWriter` + el service `PipelineRunService` ubicado en `persistence/`) + logging distribuido en 4 handlers con 4 formatos ligeramente distintos. Fase 4 colapsa esto a:

```
Pub/Sub subscription
    → PubSubListenerRegistrar (framework)
    → <handler bean concreto> (4x, cada uno un one-liner)
        → IngestEventUseCase.ingest(incomingMessage, listener, stage)   [Fase 1 port, Fase 4 impl]
            → application/IngestEventService:
                1. log.info("{listener} event: ...")                     [centralizado]
                2. construye core.PipelineEvent desde IncomingMessage
                3. PipelineEventRepositoryPort.append(coreEvent)        [Fase 3]
                4. switch(stage) → 4 ramas usando los 3 puertos out     [Fase 3]
                5. broadcaster.* (write-then-notify)                    [Fase 3]
```

Elimina 2 clases + 1 import de `persistence.*` por handler + 4 copias del boilerplate `log + append + apply`. Zero cambio en los puertos, los adapters, el schema Mongo, ni los wire-formats REST/WS.

---

## Decisiones

### D1. `IngestEventService` vive en `application/`, no en `persistence/`

**Alternativas**:
- (A) `application/IngestEventService` como paquete nuevo hermano de `core/`, `infra/`, `rest/` (plan maestro §5).
- (B) Mantener en `persistence/IngestEventService` (preserva el "lugar actual" del service, cambio mínimo).
- (C) `core/application/IngestEventService` (sub-paquete del core).

**Elegida**: (A).

**Razonamiento**:
- El plan maestro §5 ("Estructura de paquetes objetivo") explícitamente lista `application/` como paquete hermano de `core/` + `infra/` + `inbound/` + `util/`. No hay precedente histórico en el repo (es paquete nuevo) pero el nombre comunica inmediatamente la capa.
- (B) perpetúa el acoplamiento conceptual del service con la persistencia que Fase 3 ya diluyó. Mantenerlo ahí es seguir maquillando.
- (C) viola el principio del core: application depende del core (invoca `PipelineProjection` + los puertos), pero vive **afuera** del core.

**Consecuencia**: nuevo directorio `pos-entity-monitor/src/main/java/org/poscompiler/monitor/application/` + nuevo paquete de tests `src/test/java/.../application/`. Spring component scan ya cubre `org.poscompiler.monitor.*` por el `@SpringBootApplication` del root, no requiere nueva anotación.

### D2. Firma del `IngestEventUseCase` y traducción `PubSubIncomingMessage → IncomingMessage`

**Alternativas**:
- (A) `ingest(IncomingMessage, String listener, PipelineStage stage)` — 3 args explícitos, el handler construye el IncomingMessage y pasa listener name como constante. **Firma ya declarada en Fase 1**.
- (B) `ingest(IncomingMessage)` con listener embebido en el IncomingMessage + stage derivado de un `StageClassifier` nuevo en el use case.
- (C) `ingest(PubSubIncomingMessage, String, PipelineStage)` — el use case recibe el tipo del framework pubsub directamente, elimina la traducción.

**Elegida**: (A) — ya declarada en Fase 1 y confirmada en Fase 0 findings §1 (StageClassifier no se necesita).

**Razonamiento**:
- (A) tiene listener name explícito, requerido para la dedup key `(listener, messageId)` del adapter. El handler lo pasa como constante hardcoded, 1:1 con lo que hoy hace el `eventWriter.append(message, LISTENER, STAGE)`.
- (B) violaría el findings §1 (StageClassifier no se necesita porque la clasificación es declarativa via YAML + Spring DI, no inferida del payload). Añadir un StageClassifier sería arrastrar un problema upstream al monitor sin evidencia.
- (C) rompería el principio hexagonal: el core/application importaría `pubsub.*` del infra. El `IncomingMessage` del core existe precisamente para evitar eso.

**Consecuencia**: cada handler incluye un helper privado estático `toIncomingMessage(PubSubIncomingMessage) → IncomingMessage` (3-líneas). La duplicación del helper en 4 archivos es intencional: la traducción vive donde cruza la frontera (el handler es el borde `pubsub/* ↔ application/*`), no en una utility class compartida. Si en un futuro la traducción crece (p.ej. normalización de attributes, header stripping), promover a `infra/pubsub/mapper/IncomingMessageMapper` sería trivial. Hoy es overkill.

### D3. Logging centralizado con formato uniforme `"{listener} event: ..."`

**Alternativas**:
- (A) Centralizar en `IngestEventService` con formato uniforme `"{listener} event: messageId={} publishTime={} attributes={} payloadUtf8={}"` — un solo log statement, parametrizado por listener name.
- (B) Mantener el log en cada handler con el formato original ("GCS upload event:", "orchestrator-exrates event:", etc.) — preserva byte-exact el prefix, handlers quedan como 2-liners.
- (C) Doble log: handler + use case con niveles distintos (INFO + DEBUG).

**Elegida**: (A).

**Razonamiento**:
- El plan maestro §6.2 explícitamente pide centralizar: "La secuencia fija 'log + append + apply + broadcast' que hoy vive implícita entre `PubSubListenerRegistrar.dispatch` y cada handler se centraliza en `IngestEventService`".
- Los tests actuales (`GcsUploadEventHandlerTest`, los otros 3) **no afirman sobre el prefix del log** — solo sobre el contenido estructurado (`messageId=...`, `publishTime=...`, `attributes={...}`, `payloadUtf8=...`). Verificado por lectura directa (ver `assertThat(formatted).contains("messageId=...")` + los 3 similares; nunca aparece `.contains("GCS upload event")` o similar).
- Cambio textual observable: logs operacionales pasan de 4 prefijos distintos (`"GCS upload event:"`, `"orchestrator-exrates event:"`, `"worker-messaging-request event:"`, `"worker-messaging-response event:"`) a 4 prefijos derivados del listener name (`"gcs-upload event:"`, `"orchestrator-exrates event:"`, `"worker-messaging-request event:"`, `"worker-messaging-response event:"`). **Solo cambia el log del handler `GcsUploadEventHandler`**; los otros 3 ya usan el listener name verbatim.
- (B) violaría el plan y mantendría la deuda. (C) es ruido en logs sin aportar valor.

**Consecuencia**:
- 1 solo `log.info("{} event: messageId={} publishTime={} attributes={} payloadUtf8={}", listener, message.messageId(), message.publishTime(), message.attributes(), message.payloadAsUtf8())` en `IngestEventService.ingest()`.
- Elimina `Logger log` y `import org.slf4j.*` de los 4 handlers.
- Nuevo test `IngestEventServiceLogTest` con `ListAppender` para los 4 listener names (parametrizado) + 1 test para el fallback hex del payload (preservado desde `payloadAsUtf8()` del `IncomingMessage`).
- Los 4 tests de handler eliminan sus asserciones sobre `appender.list` y se concentran en verificar la delegación.
- **Nota operacional**: avisar al equipo de ops/observabilidad del cambio del prefix del log de GCS (`"GCS upload event:"` → `"gcs-upload event:"`). Si hay queries de log (Kibana, GCP Logging) que filtran por `"GCS upload event"`, deben actualizarse. Lo documento como riesgo R2 abajo.

### D4. `IngestEventService` preserva las 4 branch methods package-private

**Alternativas**:
- (A) Preservar `applyGcsUpload`, `applyOrchestrator`, `applyParserOutput`, `applyMessagingResponse` como package-private en el use case para que los tests sigan exerciendo cada rama en aislamiento (igual que hoy en `PipelineRunServiceBroadcastTest`).
- (B) Inlinear las 4 ramas en el `switch` del `ingest` — más puro arquitectónicamente, pero fuerza a los tests a construir el `IncomingMessage` + llamar al entry point público. Más indirección en tests.
- (C) Extraer las 4 ramas a classes dedicadas (`GcsUploadApplier`, `OrchestratorApplier`, ...) + inyectarlas al use case via `List<EventApplier>` o `Map<PipelineStage, EventApplier>`. Más clases, mejor para testeo + Open/Closed, peor para legibilidad del flujo end-to-end.

**Elegida**: (A).

**Razonamiento**:
- (A) preserva byte-exact los 10 asserts de `PipelineRunServiceBroadcastTest` (rebautizado a `IngestEventServiceBroadcastTest`). Los helpers `event()`/`orchestratorEvent()`/`parserEvent()`/`responseEvent()` siguen construyendo `core.PipelineEvent` y llamando a `service.applyXxx(coreEvent)` directo. **Zero cambio en los asserts broadcast, zero cambio en la estructura de los tests**.
- El entry point público `ingest(IncomingMessage, listener, stage)` queda tested en el nuevo `IngestEventServiceLogTest` + indirectamente en los integration tests (`PipelineMongoIntegrationTest`). No necesita rework de los 10 broadcast tests.
- (B) requeriría reescribir los 10 tests para que construyan `IncomingMessage` desde cero y pasen por el entry point — más código, el mismo resultado.
- (C) overkill para 4 ramas estables; añade indirección sin beneficio claro aquí.

**Consecuencia**: `IngestEventService` tiene 5 métodos públicos/package-private:
- `public void ingest(IncomingMessage, String listener, PipelineStage)` — entry point del use case.
- `void applyGcsUpload(core.PipelineEvent)`, `void applyOrchestrator(core.PipelineEvent)`, `void applyParserOutput(core.PipelineEvent)`, `void applyMessagingResponse(core.PipelineEvent)` — package-private, pin del write-then-notify.

El entry point `ingest` después del log + append simplemente hace `switch(persistedCoreEvent.stage())` y delega a los 4 applyXxx (igual que hoy en `PipelineRunService.apply`).

### D5. Un helper `toIncomingMessage` por handler (no compartido en util)

**Alternativas**:
- (A) Cada handler define su propio `private static IncomingMessage toIncomingMessage(PubSubIncomingMessage m)` idéntico (3 líneas).
- (B) Un único `infra/pubsub/mapper/IncomingMessageMapper` como `@Component` compartido por los 4 handlers.
- (C) Método estático en `IncomingMessage` del core: `IncomingMessage.fromPubSub(PubSubIncomingMessage)`.

**Elegida**: (A).

**Razonamiento**:
- Hoy no hay utilities compartidas entre handlers; cada uno es independiente. (A) preserva ese patrón.
- (B) obliga a inyectar un bean compartido en cada handler + crear el bean + testear el bean — todo para 3 líneas de traducción trivial. Overkill.
- (C) acoplaría el `core.IncomingMessage` al tipo del framework `pubsub.PubSubIncomingMessage`. **Prohibido**: core no puede importar `pubsub/*`. Violaría el guard arquitectónico.

**Consecuencia**: 4 copias del helper, verificadas por `rg "toIncomingMessage" pos-entity-monitor/src/main/java/`. Si en el futuro aparece un 5to handler (p.ej. `prices-orchestrator`) con la misma traducción, es trivial — ni se nota. Si la traducción crece (p.ej. header normalization), promover a (B) es un cambio pequeño localizado.

### D6. Eliminación completa de `PipelineRunService` + `PipelineEventWriter`

**Alternativas**:
- (A) Eliminar ambas clases por completo (plan maestro ortodoxo). Confirmado por el usuario.
- (B) Dejarlas como shims deprecated (igual técnica que Fase 3 usó para `PipelineEventWriter`). Permite rollback pero mantiene código muerto.
- (C) Eliminar solo `PipelineEventWriter` (ya deprecated); mantener `PipelineRunService` renombrado a `IngestEventService` + movido a `application/`.

**Elegida**: (A).

**Razonamiento**:
- Confirmado por el usuario en el AskQuestion previo a esta fase.
- El `PipelineEventWriter` ya está deprecated desde Fase 3 — Fase 4 lo elimina según el follow-up explícito documentado en el proposal.md de Fase 3 ("La clase `PipelineEventWriter` **se elimina** (hoy deprecated)").
- El `PipelineRunService` es un adapter con nombre histórico desactualizado (ya no sirve runs, sirve eventos de ingest). Mover + renombrar + absorber al use case es más limpio que mantener un alias.
- (B) mantiene deuda. (C) no simplifica la decisión: si se preserva el service, hay que escoger un lugar nuevo y renombrarlo → es efectivamente lo mismo que (A), solo que menos claro.

**Consecuencia**:
- `git rm pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/PipelineRunService.java`.
- `git rm pos-entity-monitor/src/main/java/org/poscompiler/monitor/persistence/PipelineEventWriter.java`.
- Test `PipelineRunServiceBroadcastTest` → move a `test/application/IngestEventServiceBroadcastTest.java` (git mv + rename class + rewrite setUp + rewrite imports; los asserts se preservan byte-exact).
- Zero rollback instantáneo. Si Fase 4 introduce una regresión, el rollback es `git revert` de este change entero, no un flip de flag.

### D7. Parsing XML/JSON permanece inline en el use case

**Alternativas**:
- (A) Inline en `IngestEventService` tal cual está hoy en `PipelineRunService` (helpers privados `extractXmlData`, `extractAcceptedCount`, `tryParseJson`, `intOrNull`, `coreChunkFromPayload`, `stripNamespace`).
- (B) Extraer a `infra/parsing/*` beans dedicados.
- (C) Split core (XML puro JDK) vs. infra (JSON con Jackson).

**Elegida**: (A) — confirmada por el usuario en el AskQuestion.

**Razonamiento**:
- Confirmada por el usuario. Preserva el scope de Fase 4 (eliminación + consolidación) sin añadir nuevos componentes.
- Jackson no puede entrar al core (prohibido por el guard). Entonces (C) introduce asimetría sin beneficio claro.
- (B) es la mejor opción arquitectónica a largo plazo (parsers testeables en aislamiento, Open/Closed sobre nuevas entidades) — se documenta como follow-up explícito **`refactor-monitor-hex-04b-extract-parsers`** opcional (ver sección "Follow-ups" abajo).

**Consecuencia**: el `IngestEventService` queda relativamente grueso (~400 LOC) pero funcionalmente idéntico al `PipelineRunService` post-Fase-3. El tamaño refleja que application/ es efectivamente infra para parsing (sin librerías de dominio puro). El riesgo de que crezca con más entidades existe → mitigación en el follow-up 4b.

### D8. Firma final del `IngestEventService`

Resumen de constructor + API pública:

```java
@Service
public class IngestEventService implements IngestEventUseCase {

    public IngestEventService(
            PipelineEventRepositoryPort eventRepositoryPort,
            PipelineRunRepositoryPort runRepositoryPort,
            PipelineItemRepositoryPort itemRepositoryPort,
            PipelineChangeBroadcaster broadcaster,
            PipelineProjection projection) { ... }

    @Override
    public void ingest(IncomingMessage message, String listener, PipelineStage stage) { ... }

    // package-private, preservados para los tests
    void applyGcsUpload(core.model.PipelineEvent event) { ... }
    void applyOrchestrator(core.model.PipelineEvent event) { ... }
    void applyParserOutput(core.model.PipelineEvent event) { ... }
    void applyMessagingResponse(core.model.PipelineEvent event) { ... }
}
```

**Nota**: 5 args en el constructor (vs. 6 del `PipelineRunService` post-Fase-3). Se elimina `PipelineEventDocumentMapper eventDocumentMapper` porque el use case construye el `core.PipelineEvent` desde cero y nunca convierte doc→core (el adapter devuelve ya core).

### D9. Tests de handler delgados — qué verifican

**Qué verifican los 4 nuevos `*EventHandlerTest`**:
- Que el handler construye correctamente el `IncomingMessage` desde el `PubSubIncomingMessage` (preserva `messageId`, `publishTime`, `payload` byte-exact, `attributes` entero).
- Que invoca `IngestEventUseCase.ingest(incomingMessage, LISTENER, STAGE)` con el listener name correcto + el stage correcto (constante hardcoded del handler).
- Zero verificación de logs (los logs vivieron ahí antes de Fase 4; ahora viven en el use case y están testeados en `IngestEventServiceLogTest`).
- Zero verificación de persistencia (es responsabilidad del use case + los adapters, cubierta por `IngestEventServiceBroadcastTest` + `PipelineMongoIntegrationTest`).

**Shape del test**:

```java
class XxxEventHandlerTest {
    private final IngestEventUseCase useCase = mock(IngestEventUseCase.class);
    private final XxxEventHandler handler = new XxxEventHandler(useCase);

    @Test
    void handleDelegatesToIngestUseCaseWithStageAndListener() {
        PubSubIncomingMessage msg = new PubSubIncomingMessage(
                "msg-1", Instant.parse("..."), "body".getBytes(UTF_8), Map.of("x-correlation-id", "cid-1"));

        handler.handle(msg);

        ArgumentCaptor<IncomingMessage> captor = ArgumentCaptor.forClass(IncomingMessage.class);
        verify(useCase).ingest(captor.capture(), eq("<listener-name>"), eq(PipelineStage.XXX));

        IncomingMessage captured = captor.getValue();
        assertEquals("msg-1", captured.messageId());
        assertArrayEquals("body".getBytes(UTF_8), captured.payload());
        // ...
    }
}
```

2 tests por handler (uno para la delegación, otro para preservación de attributes/payload byte-exact). Total: 8 tests para los 4 handlers (hoy también son 8 — 2 cada uno).

### D10. `IngestEventServiceBroadcastTest` — el 10-asserts pin

**Qué cambia** respecto a `PipelineRunServiceBroadcastTest` post-Fase-3:
- Constructor del service bajo test: 6 args → 5 args (sin `PipelineEventDocumentMapper`).
- Imports: `persistence.PipelineRunService` → `application.IngestEventService`.
- Nombre + ubicación de la clase: `test/persistence/PipelineRunServiceBroadcastTest.java` → `test/application/IngestEventServiceBroadcastTest.java` (git mv + rename).

**Qué NO cambia**:
- Los 10 métodos de test (nombres byte-exact).
- Los 10 `verify(broadcaster)...` statements byte-exact.
- Los helpers `event()`, `orchestratorEvent()`, `parserEvent()`, `responseEvent()` — siguen construyendo `core.PipelineEvent`.
- Las llamadas `service.applyXxx(coreEvent)` — las branch methods siguen siendo package-private (D4).
- Los mocks de los 3 ports + `PipelineProjection` real.

### D11. Preservación del guard arquitectónico

**`CoreNoFrameworkImportsTest`** (Fase 1) cubre `core/*`. Fase 4 **no toca el core** (ni `core/model/*`, ni `core/port/*`, ni `core/service/*`), solo añade un consumidor nuevo (`application/IngestEventService`) y elimina 2 consumidores viejos (`persistence/*`). Entonces el guard sigue verde automáticamente, sin requerir expansión.

**Qué NO cubre el guard**: `application/*`. En principio application puede importar framework (Spring `@Service`, `@Component`), por diseño del plan maestro §5. Si en el futuro queremos un guard separado para "application no debe importar `com.google.cloud.*` ni `com.mongodb.*`", es un follow-up.

---

## Alternativas globales descartadas

### A1. Mantener `PipelineRunService` + renombrar + mover

Discutida en D6. Descartada por confirmación del usuario (opción "eliminar completo"). Un simple `git mv` + `rename class` sería más barato en commits pero mantendría la historia de un service que nunca sirvió un `Run` (siempre sirvió eventos). El nombre `IngestEventService` comunica mejor su propósito.

### A2. Introducir `IngestEventApplier` por stage (abstracción Strategy)

Discutida en D4(C). Descartada por overkill: 4 stages estables en 2+ años de historia, zero plan de añadir más. El `switch(stage)` queda legible y centralizado.

### A3. Centralizar `log + append + apply` en el `PubSubListenerRegistrar`

Alternativa radical: en vez de los 4 handlers delgados, el framework pubsub pasa a invocar directamente al `IngestEventUseCase` (nuevo API `PubSubListenersProperties.ListenerDefinition` con `stage: PipelineStage` en vez de `handler: beanName`). Los 4 handlers desaparecerían.

**Descartada**: viola el invariante #1 del plan ("Framework Pub/Sub genérico ≠ handlers concretos"). El framework no sabe nada de `PipelineStage` ni de `IngestEventUseCase` — es por diseño agnóstico al dominio. Los handlers delgados preservan la indirección a cambio de 4 archivos triviales. El beneficio de "eliminar los 4 handlers" no vale romper el invariante.

### A4. Pasar el `IncomingMessage` como `byte[]` crudo al puerto

Más puro conceptualmente ("el puerto solo conoce bytes"), pero el `IncomingMessage` del core carga más contexto necesario (`messageId`, `publishTime`, `attributes`) sin cargar nada específico del framework (no `AckReplyConsumer`, no `BasicAcknowledgeablePubsubMessage`). Mantener la record como está en Fase 1 preserva la claridad.

---

## Riesgos y mitigaciones

### R1. `IngestEventService` por error inyecta `PipelineEventDocumentMapper` que ya no se necesita

**Riesgo**: Spring autowiring del `IngestEventService` puede recibir el `PipelineEventDocumentMapper` como dependencia por "inercia copy-paste del `PipelineRunService`". El mapper es inútil en el use case (el core event se construye desde cero via `IncomingMessage` + attrs, no desde un documento).

**Mitigación**:
- Constructor explícitamente definido con 5 args, zero `@Autowired` suelto.
- `IngestEventServiceLogTest` o `IngestEventServiceBroadcastTest` instancian el service directo via `new IngestEventService(...)` con los 5 args — un intento accidental de añadir el mapper falla el compile.
- Code review: el diff del `IngestEventService` versus el `PipelineRunService` original debe mostrar la eliminación del campo + constructor arg + los sitios donde lo invoca.

### R2. Cambio del prefix del log de GCS rompe queries de observabilidad

**Riesgo**: equipo de ops/observability tiene queries en Kibana / GCP Logging / Datadog que filtran por `"GCS upload event"`. Fase 4 cambia a `"gcs-upload event"` (D3). Las queries dejan de matchear.

**Mitigación**:
- Documentar en `Verificación` de proposal.md (al cerrar la fase) el cambio exacto del log prefix.
- Añadir a `AGENTS.md` en Fase 8 (actualización pendiente): "A partir de Fase 4, el log de ingest se centraliza en `IngestEventService` con formato `'{listener} event: ...'`".
- Comunicar manualmente al equipo de ops al mergear la fase (fuera del scope de este change).

### R3. Los 4 handlers duplican el helper `toIncomingMessage` → divergencia futura

**Riesgo**: alguien edita `GcsUploadEventHandler.toIncomingMessage` sin aplicar el mismo cambio a los otros 3 handlers.

**Mitigación**:
- El helper son 3 líneas puramente mecánicas (`new IncomingMessage(m.messageId(), m.publishTime(), m.payload(), m.attributes())`). No tiene lógica.
- Si alguna vez cambia (p.ej. normalización de attributes), promover a `infra/pubsub/mapper/IncomingMessageMapper` es un extract-method automatizado del IDE.
- Documentado explícitamente en D5. En code review, un diff que modifique 1 solo helper es señal de buscar los otros 3.

### R4. `PipelineMongoIntegrationTest` requiere ajuste si Spring no autowirea bien el nuevo use case

**Riesgo**: Spring puede no resolver el bean `IngestEventUseCase` correctamente si hay ambigüedad (p.ej. Spring Data crea un bean con el mismo nombre, o algo similar).

**Mitigación**:
- El port `IngestEventUseCase` solo tiene una implementación (`IngestEventService` con `@Service`). Spring debe resolverlo sin ambigüedad.
- Si falla, el fallback inmediato es anotar el service con `@Service("ingestEventUseCase")` para forzar el nombre del bean.
- `MonitorApplicationTests` ya verifica que el contexto arranca con los 4 handlers + mocks del Pub/Sub stack; si Spring no cablea, falla al arranque — fail-fast.

### R5. Testing del log centralizado puede ser frágil

**Riesgo**: `IngestEventServiceLogTest` usa `ListAppender<ILoggingEvent>` para verificar el log. Si el formato cambia por error (orden de args, placeholders), el test lo detecta — pero puede ser frágil ante cambios inocuos (p.ej. agregar un campo nuevo al log).

**Mitigación**:
- Los asserts del test se limitan a `.contains(...)` sobre los 5 campos relevantes (`messageId=`, `publishTime=`, `attributes`, `payloadUtf8=`, y el prefix listener). Zero regex rígida.
- Si en el futuro añadimos un campo al log (p.ej. `receivedAt`), el test sigue pasando (porque solo verifica presencia, no exclusión).

---

## Alternativas de secuenciación

### S1. Hacer este change en 2 PRs (handlers primero, luego service)

Alternativa: PR1 reescribe los 4 handlers inyectando `IngestEventUseCase` que todavía es implementado por un wrapper temporal del `PipelineRunService`. PR2 colapsa el wrapper + mueve + rename a `application/IngestEventService`.

**Descartada**: añade complejidad (el wrapper temporal es puro overhead). Fase 4 es relativamente pequeña (~7 archivos main + ~6 test); un solo change es manejable y la verificación `mvn test` cubre todo end-to-end.

### S2. Hacer este change después de Fase 5 (WS port)

Alternativa: primero Fase 5 (extraer `DomainEventPublisherPort` del broadcaster), luego Fase 4 cablea el use case con el puerto en vez del broadcaster directo.

**Descartada**: el plan maestro §7 lista explícitamente Fase 4 antes de Fase 5. El `IngestEventService` puede depender temporalmente del `PipelineChangeBroadcaster` concreto (igual que hoy el `PipelineRunService`), y Fase 5 reemplaza esa dependencia por el puerto. Ese orden minimiza el blast radius por fase.

---

## Follow-ups documentados

### Fase 5 (`refactor-monitor-hex-05-ws-ports`)

- Extraer `DomainEventPublisherPort` del broadcaster. `IngestEventService` cambia de depender de `PipelineChangeBroadcaster` concreto a depender de `DomainEventPublisherPort` (interfaz). El port se implementa por un adapter en `infra/websocket/`.
- `IngestEventServiceBroadcastTest` sigue válido byte-exact — el broadcaster mock se reemplaza por un mock del puerto, los 10 asserts no cambian.

### Fase 4b opcional (`refactor-monitor-hex-04b-extract-parsers`)

- Extraer parsing a `infra/parsing/*` como `@Component` beans dedicados:
  - `OrchestratorPayloadParser`: parsea el JSON del orchestrator, devuelve un value object con `(size, md5Hash, chunkIndex, startLine, endLine, filePath)`.
  - `ParserXmlExtractor`: parsea el XML del parser worker, devuelve `ParsedXmlData`.
  - `MessagingResponsePayloadParser`: parsea el JSON del response, devuelve `(acceptedCount)`.
- Inyectar los 3 beans en `IngestEventService`. Reduce el use case a ~250 LOC (puro dispatch + logging + construcción de core event).
- Habilita testing granular del parsing + reduce la coupling de application/* con `com.fasterxml.jackson.*`.
- No bloquea nada; se puede hacer en cualquier momento después de Fase 4.

### Fase 8 (`refactor-monitor-hex-08-cleanup-verify`)

- Verificar que ningún archivo bajo `application/` importa `com.google.cloud.*` ni `com.mongodb.*`. Añadir un guard arquitectónico similar a `CoreNoFrameworkImportsTest` para application.
- Actualizar `AGENTS.md` con la nueva ubicación del use case + el cambio del log prefix de GCS (R2).
