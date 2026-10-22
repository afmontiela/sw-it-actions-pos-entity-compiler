# Design — Fase 6 · REST queries re-cableadas al core

## Contexto

Fase 6 es la última fase estructural de la serie `refactor-monitor-hex-*` antes de la limpieza final (Fase 7 consolida la externalhealth, Fase 8 el guard arquitectónico + AGENTS). Al terminarla:

- Los 3 controllers REST dependen SOLO de los 3 use case ports del core + `PipelineRestProperties`.
- La construcción de queries Mongo dinámicas (`Criteria`/`Query`) vive 100% en los 3 adapters Mongo.
- Los mappers REST transforman `core.model.*` records → DTOs, cortando el último uso de `persistence.model.*` desde fuera de infra.
- `CoreNoFrameworkImportsTest` queda listo para extenderse a `application/*` en Fase 8 (pending work).

## Decisiones

### D1 — Criteria records con campos nullable (elegido)

**Problema**: ¿Cómo representa el core "filtro opcional"? Los 2 endpoints de listado filtrado (`/runs`, `/events`) + `/runs/{cid}/items` aceptan 3-5 filtros opcionales cada uno (status, entity, from, to, listener, stage, correlationId...). El criteria record vive en `core/port/in/` y es el contrato que atraviesa la frontera inbound.

**Opciones consideradas**:

1. **Record con campos nullable** (`String status`, `Instant from`, `Instant to`, ...): "ausente" = `null`. Idiomático Java moderno, zero wrappers, el reader (service → adapter) hace `if (criteria.status() != null) query.addCriteria(...)`.
2. **Record con `Optional<T>` fields**: expresa la opcionalidad en el tipo. Es técnicamente más preciso pero verboso (todos los call sites hacen `.ifPresent(...)`), y Jackson/JDK recomiendan evitar `Optional` como campo de record (los deserializers lo tratan como opcional al nivel JSON, confunden la semántica).
3. **Builder + required/optional explícito**: 3 clases nuevas con builder. Overkill para un POJO plano.
4. **Un `Map<String,Object>` genérico**: tipo-inseguro, pierde el enum tipado del core.

**Decisión del user**: `nullable_fields`. Record con fields nullable, el adapter chequea `!= null` por campo.

**Rationale**:
- Paridad con el estilo que ya usan `PipelineRun` y `PipelineItem` en core: fields opcionales como `md5Hash`, `completedAt`, `source.uploadEventId` ya son nullable.
- Zero wrapping overhead en la ruta hot (lectura REST se paginará, no se quiere objeto Optional por filtro por request).
- La opcionalidad del parámetro HTTP ya se expresa en el controller como `@RequestParam(required = false) String status` — mantener la consistencia con `null` fluye natural.

**Consecuencia**: los compact constructors de los records normalizan "" (string vacío) → null para los campos string, de modo que `?listener=` en la query string se trata como "sin filtro" (igual que hoy). Para los `Instant` nulos pasan tal cual. Para los enums ya se parsea en el controller (si llega como string vacío lo convierte a null antes).

### D2 — Enum tipado del core en el criteria (elegido)

**Problema**: ¿Qué tipo tienen los campos `status` y `stage` dentro de los criteria?

**Opciones consideradas**:

1. **Enum tipado del core**: `PipelineRunStatus status`, `PipelineItemStatus status`, `PipelineStage stage`. El parseo String → enum (y el error 400 "Invalid run status: ...") vive en el controller.
2. **`String status`**: el core recibe el string, lo valida, y lanza. Mantiene la validación en un solo lugar pero reintroduce acoplamiento primitivo en el contrato del use case.
3. **Enum "wire" separado + enum "core"**: dos enums con los mismos valores, uno expuesto en el criteria del port, otro en el core model. Duplicación sin beneficio.

**Decisión del user**: `typed_enum_core`. El criteria usa el enum del core; el controller parsea.

**Rationale**:
- Los enums del core (`PipelineRunStatus`, `PipelineItemStatus`, `PipelineStage`) ya existen desde Fase 1-3, son el idioma del dominio.
- Un service que recibe `PipelineRunStatus` NO puede ser invocado con un string inválido — el compilador lo garantiza. Esto es exactamente para lo que existen los enums tipados.
- El controller preserva byte-exact el mensaje de error 400 actual (`"Invalid run status: 'FOO'. Expected one of: UPLOADED, DISPATCHED, ..."`), porque ES una invariante del contrato HTTP que los tests pinnean. La validación "qué valores son válidos" vive naturalmente a nivel HTTP (traducción del wire).

**Consecuencia**: el controller `PipelineRunsController` tiene un pequeño helper `parseStatus(raw) → PipelineRunStatus | null | throws` que hace `return raw == null || raw.isBlank() ? null : PipelineRunStatus.valueOf(raw.toUpperCase());`, capturando `IllegalArgumentException` y rethrowing con mensaje enriquecido. Hoy ya existe inline — se mueve a helper privado del controller.

### D3 — `PageOf<T>` nuevo en core (elegido)

**Problema**: ¿Cómo representar el "resultado paginado" en el contrato del port in?

**Opciones consideradas**:

1. **Nuevo `PageOf<T>` en `core/port/in/`**: record con 4 fields idéntico shape que `PageResponse<T>` del REST, pero zero anotaciones Jackson, zero import de `rest.*`. REST mapea 1:1 vía `PageResponse.of(pageOf.items().stream().map(...).toList(), pageOf.totalCount(), ...)`.
2. **Reusar `PageResponse<T>` del REST**: el use case port devuelve `PageResponse<PipelineRun>` directo. Elimina 1 record pero violaría la direccionalidad hex: core NO puede importar de `rest/*`.
3. **Reusar `org.springframework.data.domain.Page<T>`**: existe, es la convención Spring. Pero importa Spring Data en el core (viola `CoreNoFrameworkImportsTest`).
4. **Devolver tupla `(List<T>, long)` sin wrapper**: múltiples valores de retorno → requiere record ad-hoc per método. Mismo trabajo, menos reusable.

**Decisión del user**: `new_core_pageof`.

**Rationale**:
- Mantiene el core aislado de REST y de Spring Data.
- El shape idéntico a `PageResponse` hace que el mapper REST sea una línea.
- Permite ampliar en el futuro con metadatos sin romper el REST (`PageOf` puede ganar un campo `cursor` para keyset-pagination; el REST elige si exponerlo).
- Pequeño y auto-explicativo: `record PageOf<T>(List<T> items, long totalCount, int page, int pageSize)`.

**Consecuencia**: el adapter Mongo construye el `PageOf` directamente (no un `Page<T>` de Spring Data), inyectando el `count` + el `find` como dos llamadas al template (igual que hoy en los controllers). Fase 8 podría considerar un `PaginationHelper` compartido, pero por ahora cada adapter lo arma inline.

### D4 — Ubicación del clamp de `pageSize` (clamp en el controller)

**Problema**: `pageSize > monitor.api.max-page-size` se clampa silenciosamente al valor max. ¿Dónde vive esa lógica?

**Opciones**:

1. **En el controller** (como hoy): el controller lee `PipelineRestProperties`, aplica el clamp, y pasa el criteria con el `pageSize` final al service.
2. **En el service**: el service recibe el criteria con el valor crudo (incluso 9999), aplica el clamp usando la config inyectada.
3. **En el adapter**: el port recibe el valor crudo, el adapter clampa antes de pasarlo a `Query.limit(...)`.

**Decisión**: #1, en el controller. Rationale:
- El clamp es una regla **HTTP** ("protege al servidor de queries que piden 1M items"), no de dominio ("un `PageOf.pageSize = 9999` sigue siendo matemáticamente válido").
- `PipelineRestProperties` ya existe scoped al prefix `monitor.api.*` — natural que lo lea el controller REST.
- Mantiene los criteria del core puros de "config de infra REST": si mañana hubiera otro inbound adapter (CLI, gRPC), no heredaría el clamp del REST.
- Preserva byte-exact el test `clampsPageSizeToMax` (`?pageSize=9999 → "pageSize":200`).

**Consecuencia**: los criteria records aceptan **cualquier** `pageSize` positivo. Un `pageSize = 0` o negativo lo valida el compact constructor con `Math.max(1, pageSize)` (defensa: previene division-by-zero futuro), y `page < 0` se normaliza a `0`. Esta es la misma normalización que hoy aplica el controller.

### D5 — Dónde vive la invariante "al menos un filtro" del `/events`

**Problema**: El endpoint `/events` requiere `correlationId`, `listener`, O `stage` presente, si no `400`. ¿Dónde vive la validación?

**Opciones**:

1. **Solo en el controller**: la lógica actual. Mantiene core libre de validación específica del endpoint.
2. **Solo en el record** (compact constructor del `EventListCriteria`): mueve la invariante al core. Pros: zero duplicación. Cons: el error se traduce a 500 (sin un handler específico) a menos que el controller la capture y transforme a 400.
3. **En AMBOS** (defense in depth): el controller valida primero (traducción HTTP → 400 con mensaje byte-exact), si por bug se pasa, el record también lanza `IllegalArgumentException`.

**Decisión**: #3. Rationale:
- Preserva byte-exact el mensaje de error HTTP actual (`"At least one filter is required: correlationId, listener, or stage"`) con 400.
- El record protege el dominio ante un bug: si un futuro adapter inbound construye un `EventListCriteria` sin filtros, falla fast en vez de generar un scan global de Mongo.
- La duplicación es muy pequeña (una línea `if (...) throw ...` en cada lado) y no tiene costo semántico.

**Consecuencia**: el compact constructor del `EventListCriteria` chequea `correlationId == null && (listener == null || listener.isBlank()) && stage == null` → `IllegalArgumentException`. El `GlobalExceptionHandler` ya traduce `IllegalArgumentException` → 400, pero el mensaje genérico sería distinto; por eso el controller también chequea primero con el mensaje preciso.

### D6 — `PipelineRunNotFoundException` en core/service, no en rest

**Problema**: Hoy el `PipelineNotFoundException` vive en `rest/` (lo usa el controller + lo captura `GlobalExceptionHandler`). ¿Dónde pone Fase 6 el "run no existe" cuando lo lanza el service para `listItemsOfRun`?

**Opciones**:

1. **Nueva excepción `core/service/PipelineRunNotFoundException`**: tipo pura del core, el REST adapter la captura y la traduce a la `PipelineNotFoundException` del REST (o directamente a 404). El REST queda libre de tener que "adivinar" si el run existe antes de pedir items.
2. **El service devuelve `Optional.empty()` + un flag "runExists"**: contrato sucio, requiere wrapper.
3. **El service devuelve `PageOf.empty()` si el run no existe**: el controller no puede distinguir "run no existe" de "run existe pero no tiene items" sin otra llamada. Pierde la invariante.

**Decisión**: #1. Rationale:
- La excepción expresa una invariante del dominio ("no se piden items de un run inexistente"), no un detalle HTTP.
- Encapsula el chequeo `runPort.findById(cid).orElseThrow(...)` adentro del service — zero duplicación entre controller y service.
- El REST adapter captura esa excepción y la mapea a `PipelineNotFoundException.forRun(cid)` (o directamente responde 404). Fase 7-8 podrá consolidar un adapter de errores.

**Consecuencia**: nueva clase `core/service/PipelineRunNotFoundException` (RuntimeException). El `GlobalExceptionHandler` del REST se extiende para capturarla y responder 404 con el mismo shape que ya devuelve para `PipelineNotFoundException` (compartir mensaje).

### D7 — Opcional: no crear excepciones para `findById` individual

**Problema**: `findById(cid)` / `findById(fileName)` / `findById(eventId)` pueden devolver vacío. ¿Lanza el use case o devuelve `Optional`?

**Opciones**:

1. **Devolver `Optional`**: deja al controller decidir qué hacer (traducir a 404). Simple, idiomático Java.
2. **Lanzar excepción tipada**: `PipelineRunNotFoundException` / `PipelineItemNotFoundException` / `PipelineEventNotFoundException`. Fuerza al controller a decidir.

**Decisión**: `Optional`. Rationale:
- Es la convención actual (ya devuelven `Optional` los puertos out en Fase 1-3; los use cases propagan).
- Zero excepciones nuevas por "no existe en findById".
- La única excepción que vale añadir es `PipelineRunNotFoundException` (D6), porque es una **precondición** del método (`listItemsOfRun` requiere que el run exista, no es un "lookup" opcional).

**Consecuencia**: los 3 `findById` del use case devuelven `Optional<T>`. El controller hace `.orElseThrow(() -> new PipelineNotFoundException.forRun(cid))` como hoy.

### D8 — El controller sigue inyectando `PipelineRestProperties`

**Problema**: ¿`PipelineRestProperties` (`default-page-size`, `max-page-size`) sigue en REST o se mueve a algún lugar del core?

**Decisión**: se queda en REST. Rationale:
- Es config HTTP (ver D4).
- Si se moviera al core, el core importaría `@ConfigurationProperties` (anotación Spring) y rompería `CoreNoFrameworkImportsTest`.

**Consecuencia**: `rest/PipelineRestProperties.java` se queda tal como está. Los 3 controllers lo inyectan + lo usan para `defaultPageSize` + `maxPageSize` en el clamp.

### D9 — Testing: stubear use cases vs. adapters

**Problema**: ¿Qué stubean los `*ControllerTest` ahora?

**Opciones**:

1. **Mock de `QueryPipelineXxxUseCase`**: tests cortos y expresivos, enfocados en "controller traduce HTTP ↔ caso de uso". Para los filtros, hacer `ArgumentCaptor<RunListCriteria>` para pinnear que el controller construye el criteria correcto.
2. **Mock de `PipelineXxxRepositoryPort`** (saltearse el service): tests menos legibles, duplica lógica en el setup.
3. **Mock de `MongoTemplate` + los 3 repos** (como hoy): rompería la abstracción Fase 6.

**Decisión**: #1. Rationale:
- Alinea tests con la nueva arquitectura: controller depende del use case, test también.
- El contrato "controller construye correctamente `RunListCriteria` desde `?status=X&entity=Y&from=Z&...`" ES una invariante que vale pinnear (hoy está implícita en el mock de `mongoTemplate.find(...)` + `Query` inspection).
- Los services `QueryPipelineRunService` se cubren con `QueryPipelineRunServiceTest` (opcional) donde se mockea el port out — tests separados por capa, cada uno enfocado.

**Consecuencia**: `PipelineRestTestSupport.StubbedCollaboratorsConfig` se simplifica masivamente — zero `MongoTemplate` custom, zero stubs de `MongoConverter`. Se mantienen las 3 autoconfigs de Mongo excluidas (necesario) pero el bean `MongoTemplate` ya no hace falta inyectar en el contexto si ningún controller lo pide. Decisión práctica: mantenerlo como `@Primary @Bean mock(MongoTemplate.class)` como safety net por si algún autoconfig suyo (p.ej. `GridFsTemplate`) todavía lo pide — zero costo.

### D10 — Dónde vive la validación del `ObjectId.isValid(hex)` del `/events/{id}`

**Problema**: El endpoint `GET /events/{id}` valida que `id` sea un hex de 24 chars antes de pedirlo al repo. Hoy la validación vive en el controller. ¿Se mueve al core?

**Decisión**: se queda en el controller. Rationale:
- Es una validación wire-level ("el path variable es un hex válido para Mongo") que no tiene sentido en un contexto no-Mongo.
- Preserva byte-exact el mensaje de error 400 (`"Invalid eventId: ..."`).
- Si el use case lo llamara con un hex inválido, el adapter Mongo lanzaría `IllegalArgumentException` del driver y el `GlobalExceptionHandler` lo convertiría a 400 con mensaje genérico — pierde el mensaje preciso.

**Consecuencia**: `PipelineEventsController.getEventDetail` sigue haciendo `if (!ObjectId.isValid(hex)) throw new IllegalArgumentException("Invalid eventId: ...")` **antes** de invocar al use case.

## Riesgos

### R1 — Regresión en el shape del JSON

**Síntoma**: un mapper nuevo (desde `core.model.*`) emite un campo con nombre o formato distinto al mapper actual (desde `persistence.model.*`), rompiendo el UI o el test.

**Mitigación**:
- Los 24 tests del REST hacen asserts sobre el **texto del JSON** (`assertTrue(body.contains("\"status\":\"COMPLETED\""))`), funcionan como pin del shape.
- Los nuevos mappers se escriben con los mismos nombres de campo (los records del core preservan `correlationId`, `entity`, `status`, `uploadedAt`, etc. idénticos al `@Document`).
- La conversión hex ↔ `ObjectId` ya la resuelve el adapter de Fase 3 (los records del core exponen `String`, no `ObjectId`), así que el mapper REST solo copia strings.
- Verificación extra en tasks: comparar los DTOs devueltos por el mapper viejo vs. nuevo con los mismos datos (`PipelineMappersTest`).

### R2 — Error 400 no preservado byte-exact

**Síntoma**: el mensaje "Invalid run status: 'FOO'. Expected one of: ..." cambia porque el enum parseo ahora emite otro texto.

**Mitigación**:
- El controller preserva el helper de parseo con el mensaje literal.
- Tests `returns400ForInvalidStatus` + sus hermanos pinean el mensaje con `assertTrue(body.contains("Invalid run status"))` — se dejan como están.

### R3 — Invariante "al menos un filtro" del `/events` doble-ejecutada

**Síntoma**: el controller valida + el record también valida → mensaje duplicado o 500 por `IllegalArgumentException` sin captura.

**Mitigación**:
- Controller valida PRIMERO con mensaje byte-exact → tira `IllegalArgumentException` que `GlobalExceptionHandler` ya mapea a 400 con el mensaje preciso.
- El record vuelve a validar como defense-in-depth, pero si el controller funcionó bien, nunca se llega.
- Test opcional: `EventListCriteriaTest.rejectsEmptyFilters` cubre el constructor del record.

### R4 — `PipelineRestProperties` no disponible en el contexto de test

**Síntoma**: el controller inyecta `PipelineRestProperties` + los tests del REST pierden la bean al cambiar la autoconfig.

**Mitigación**: `PipelineRestProperties` ya se carga vía `@EnableConfigurationProperties(PipelineRestProperties.class)` en una `@Configuration` que no se toca. Zero cambios al scan.

### R5 — El `MongoPipelineXxxRepositoryAdapter` ahora depende de los 3 criteria records del core

**Síntoma**: el adapter importa `core.port.in.RunListCriteria`. ¿Es correcto que un adapter `infra/mongo/*` importe un record del `port.in`?

**Mitigación**:
- Es correcto: los **outbound ports** (`PipelineRunRepositoryPort` en `core/port/out/`) referencian el criteria. El adapter implementa el port out, no el port in.
- Decisión arquitectónica: los criteria viven en `core/port/in/` porque son contratos del **inbound** (lo que el controller construye y entrega al use case). Al propagarse al port out, el core los re-exporta.
- Alternativa descartada: duplicar los criteria en `core/port/out/`. Over-engineering sin beneficio.
- Fase 8: podría consolidar los criteria en `core/criteria/` como paquete neutral si queda más limpio. No es blocker.

### R6 — `PipelineRunNotFoundException` conflicta con `PipelineNotFoundException` del REST

**Síntoma**: dos excepciones con nombres similares, posible confusión.

**Mitigación**:
- Nombres explícitos: `core.service.PipelineRunNotFoundException` (core) ↔ `rest.PipelineNotFoundException` (REST, con factory methods `forRun`, `forItem`, `forEvent`).
- Documentar en el javadoc de cada una la relación + que el `GlobalExceptionHandler` traduce la de core → la de REST (o 404 directo).

### R7 — El controller `/events` acepta `?stage=XXX` que no es parseable

**Síntoma**: hoy el controller valida con `PipelineStage.valueOf(raw.toUpperCase())` y lanza 400 "Invalid stage: ...". Si el helper nuevo cambia el mensaje, test cae.

**Mitigación**: helper byte-exact al actual, test `returns400ForInvalidStage` se preserva.

## Follow-ups (fuera de esta fase)

- **Fase 7**: Consolidar `health/*` como adapter inbound (prober) + outbound (publisher). Hoy el prober está en `health/` directo, se moverá a `infra/http/` + `application/`.
- **Fase 8**: Extender `CoreNoFrameworkImportsTest` para cubrir `application/*` (prohibir Spring Data, Jackson). Decidir si eliminar `persistence.model.*` + los 3 repos legacy (si zero clase externa los usa después de Fase 6, se pueden borrar).
- **Keyset pagination**: `PageOf<T>` podría extenderse con `cursor` para colecciones grandes (`pipelineEvents` crece infinito). Fuera de scope de la refactor.
- **Centralización del `PaginationHelper`**: los 3 adapters Mongo arman el `PageOf` inline (3 bloques similares de `count + find + wrap`). Se podría extraer a un helper compartido. Fuera de scope.
