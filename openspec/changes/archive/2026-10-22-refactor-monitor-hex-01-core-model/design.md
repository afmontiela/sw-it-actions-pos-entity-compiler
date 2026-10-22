# Design

## Context

Esta fase ejecuta el §7 "Fase 1" del plan maestro `refactor-hexagonal-pos-entity-monitor.md`. Los findings de `refactor-monitor-hex-00-prep` fijaron 3 restricciones concretas que condicionan el diseño:

- Los 4 handlers asignan `PipelineStage` como constante hardcoded (categoría A); no se necesita un `StageClassifier`.
- Blast radius de los 3 `@Document` es bajo (4 archivos C+D de `src/main`); nadie fuera de `persistence/` + `rest/` + `events/` los importa.
- 22/28 clases de test tienen semántica estable y 11 son invariantes 🔒 — cualquier modificación es señal de regresión.

El modelo persistente actual (`persistence/model/PipelineRun.java`, 348 LOC; `PipelineItem.java`, 240 LOC; `PipelineEvent.java`, 135 LOC) usa clases POJO con getters/setters, 4 enums nested (`PipelineRun.Status`, `PipelineItem.Status`), 5 structs nested (`Source`, `Chunk`, `Counters`, `Parsed`, `Response`), y 5 referencias a `org.bson.types.ObjectId` para IDs y back-references cross-collection. Spring Data Mongo lee los nombres de campos directamente del nombre Java (sin `@Field` por diseño — camelCase consolidado) y las anotaciones `@CompoundIndexes` son declarativas (los índices reales los crea `MongoIndexInitializer`, no Spring Data).

Para el core/ no es viable arrastrar `org.bson.*` ni `org.springframework.data.*`. El modelo de dominio tiene que ser isomorfo al persistente en información (sin pérdida de datos al mapear `document ↔ core` en Fase 3), pero libre de anotaciones y de tipos de la infraestructura.

Ver `proposal.md` sección "Why" para la motivación completa.

## Goals / Non-Goals

**Goals:**

- Dejar listas las interfaces de puertos (`port/in`, `port/out`) para que las Fases 2-7 puedan implementarlas una por una, sin que ninguna fase tenga que inventar un contrato nuevo.
- Dejar listos los tipos de dominio (`model/*`) para que la Fase 2 (`PipelineProjection`) pueda operar sobre ellos sin tocar persistencia ni WebSocket.
- Hacer que la restricción arquitectónica central ("nada en `core/` importa Spring/Mongo/GCP/Jackson/WS") sea verificable automáticamente desde hoy, no manualmente desde la Fase 8.
- Cero cambios observables (REST, WS, Mongo, logs, env vars) — el build queda estructuralmente modificado pero funcionalmente idéntico.

**Non-Goals:**

- NO renombrar los `@Document` existentes (`PipelineRun`, `PipelineItem`, `PipelineEvent`) — eso es Fase 3.
- NO escribir mappers con lógica real — Fase 3.
- NO cablear ningún puerto a un adapter concreto — eso ocurre en Fases 2 (`PipelineProjection`), 3 (adapters Mongo), 4 (handlers delgados), 5 (adapter WS), 6 (controllers), 7 (prober).
- NO introducir ArchUnit — el test guard se implementa con `java.nio.file.Files.walk` + regex puro (más simple, cero deps nuevas, suficiente para la invariante).
- NO modificar `src/main/java/.../pubsub/*` — invariante #1 del plan maestro (framework genérico intacto). El `PubSubIncomingMessage` existente coexiste con el nuevo `IncomingMessage` del core; la unificación es Fase 4.
- NO declarar nuevos requirements en el spec del sistema — ver `.openspec.yaml` con `skip_specs: true`. La fase es aditiva estructural; la verificación formal de "nada en `core/` importa X" como requirement del spec llega en Fase 8.

## Decisions

### D1 — Records inmutables, no POJOs con getters/setters

Los 3 tipos agregados del core (`PipelineRun`, `PipelineItem`, `PipelineEvent`) y la abstracción de mensaje (`IncomingMessage`) son `record` de Java 21, con sub-structs también como `record` nested. Rationale:

- **Inmutabilidad**: el core no debe mutar entidades; cualquier transición de estado produce un valor nuevo (Fase 2: `PipelineProjection.apply(current, event) → UpsertSpec`). Los `@Document` actuales son mutables (setters) sólo porque Spring Data lo requiere; el core no tiene esa restricción.
- **Zero boilerplate**: ahorra ~250 LOC de getters/setters acumulados.
- **Compatibilidad con sub-structs**: `record PipelineRun(..., Source source, List<Chunk> chunks, Counters counters, ...)` + `record Source(...)` + `record Chunk(...)` + `record Counters(...)` queda nested dentro del archivo del aggregate root — mismo patrón que los `@Document` actuales, misma legibilidad, menos código.
- **Null-safety**: los records con `null` donde los `@Document` usan `null` (reordering: `source.size` null hasta que llegue el upload) se preservan. Los `List<Chunk>` por default se inicializan con `List.of()` en el constructor compacto para evitar NPE.

Alternativas descartadas:
- **POJOs mutables como hoy** → arrastra el patrón que el refactor quiere eliminar.
- **Records sin sub-structs (todo flat)** → rompe el isomorfismo con el documento Mongo y complica el mapper de Fase 3.

### D2 — IDs como `String` hex, no `ObjectId`

Los 5 campos que hoy son `org.bson.types.ObjectId` (`PipelineEvent.id`, `PipelineRun.Source.uploadEventId`, `PipelineRun.Source.orchestratorEventId`, `PipelineItem.Parsed.eventId`, `PipelineItem.Response.eventId`) se exponen en el core como `String` conteniendo la representación hex de 24 caracteres (lo mismo que `ObjectId.toHexString()`). Rationale:

- `org.bson.*` es una dependencia de infraestructura Mongo; importarlo en el core viola la invariante central.
- El `String` hex ya es el formato de contrato externo: `GET /api/pipeline/events/{eventId}` acepta un hex de 24 chars y hace `ObjectId.isValid(eventId)` manualmente (ver `PipelineEventsController`). El core maneja la misma representación que el REST, el adapter Mongo traduce a `ObjectId`.
- Validación: no se añade value object (`EventRef`, `EventId`) en esta fase — mantener `String` reduce ruido ahora, el value object se puede refactorizar más adelante sin tocar persistencia ni REST (es cambio localizado al core).

Alternativas descartadas:
- **Value object `EventRef`** → añade clases + mappers extra sin beneficio claro en Fase 1; se puede introducir después si la Fase 2 lo necesita.
- **`UUID`** → cambiaría el contrato persistido (los IDs de Mongo seguirían siendo `ObjectId`, el core usaría `UUID` desincronizado).

### D3 — Enums de status como top-level, no nested

`PipelineRun.Status` → `PipelineRunStatus` (top-level en `core/model/`). Ídem `PipelineItem.Status` → `PipelineItemStatus`. Rationale:

- Los records nested + enums nested dentro del mismo file produce FQCN larga (`PipelineRun.PipelineRunStatus` o `PipelineRun.Status`) poco legible en firmas de puertos (`Optional<PipelineRun> findByStatus(PipelineRunStatus status, ...)`).
- Separar los enums top-level evita el acoplamiento sintáctico y permite que las queries de los puertos los importen sin importar también el aggregate root.
- El contrato REST ya los expone como strings top-level (`?status=COMPLETED`), no como qualified names.

Alternativa descartada:
- **Mantener nested** → se evaluó; pierde en legibilidad de las firmas de puertos y no gana nada (los valores del enum siguen siendo los mismos y el mapper Fase 3 no requiere diferencia).

### D4 — `IncomingMessage` del core duplica `PubSubIncomingMessage` (coexistencia hasta Fase 4)

El framework `pubsub/*` queda intacto (invariante #1) — `PubSubIncomingMessage` sigue existiendo tal cual, con su lógica de `payloadAsUtf8()` (UTF-8 lossless + hex fallback). El core introduce **otro** record, `core.model.IncomingMessage`, con **mismos** campos (`messageId`, `publishTime`, `payload`, `attributes`) y **misma** semántica de `payloadAsUtf8()`. Rationale:

- Fase 1 NO toca `pubsub/*` (invariante). El `PubSubIncomingMessage` sigue siendo el tipo que el framework le pasa al handler.
- Fase 4 es la que une los dos: el handler delgado traduce `PubSubIncomingMessage → IncomingMessage` al borde (en 1 línea) y pasa el core type al `IngestEventUseCase`.
- Duplicar temporalmente ~15 LOC es aceptable; eliminar el duplicado en Fase 4 es trivial (los dos tipos son isomorfos byte-exact).
- Alternativa "hacer que `PubSubIncomingMessage implements IncomingMessage`" o "crear una superinterface" fue descartada porque obliga a tocar `pubsub/*` o a crear una dependencia circular `pubsub → core` que el adapter Pub/Sub tendrá que invertir en Fase 4 de todos modos.

Alternativa descartada:
- **Reutilizar `PubSubIncomingMessage` desde el core** → el core importaría `pubsub/*`, aunque el record no tiene dependencias GCP. Esto es correcto hoy, pero convierte un adapter de infra en una dependencia del dominio — rompe la direccionalidad de puertos.

### D5 — Puertos con firmas MÍNIMAS (solo lo que la Fase 2 necesitará)

Las interfaces de puertos en `port/in` y `port/out` exponen el **mínimo** suficiente para compilar: `findById`, `save`/`upsert` básico, y métodos de notificación. Las queries ricas (paginación con filtros múltiples, dynamic criteria, dedupe por `(listener, messageId)`) se posponen a Fase 3, cuando el adapter Mongo las implementa y las firmas se pueden derivar de los call-sites reales. Rationale:

- Cerrar un contrato prematuro (todas las queries de los 3 controllers REST + los lookups de `PipelineRunService`) multiplica la superficie en Fase 1 sin ningún call-site que las use todavía. Las firmas quedarían inventadas y luego habría que modificarlas en Fase 3 al descubrir casos que no se habían anticipado.
- Las firmas mínimas (`Optional<PipelineRun> findById(String correlationId)`, `void upsert(PipelineRun run)`) son suficientes para que Fase 2 escriba `PipelineProjection` con tipos del core. Fase 3 extiende las interfaces cuando mueva las queries de los controllers.
- Nadie usa los puertos en Fase 1 — expandirlos no cambia la red de seguridad del test guard.

Las firmas iniciales exactas (contratos públicos de cada port) quedan documentadas en `tasks.md` sección 2 y 3. Resumen de las 4 interfaces de out:

- `PipelineEventRepositoryPort`: `PipelineEvent append(PipelineEvent event)` (devuelve el existente si `(listener, messageId)` ya está, el nuevo si lo inserta), `Optional<PipelineEvent> findById(String id)`.
- `PipelineRunRepositoryPort`: `Optional<PipelineRun> findById(String correlationId)`, `void upsert(PipelineRun run)`.
- `PipelineItemRepositoryPort`: `Optional<PipelineItem> findById(String fileName)`, `void upsert(PipelineItem item)`.
- `DomainEventPublisherPort`: `void runChanged(String correlationId, Instant updatedAt, boolean isNew)`, `void itemChanged(String fileName, String correlationId, Instant updatedAt)`, `void externalHealthChanged(String endpointName, String status, Instant changedAt, Instant lastCheckedAt)`.

Las 4 interfaces de in (`IngestEventUseCase`, `QueryPipeline{Run,Item,Event}UseCase`) tienen 1-2 métodos cada una (el mínimo para que Fase 2 implemente `IngestEventUseCase` + Fase 6 implemente las queries).

Alternativa descartada:
- **Diseñar los puertos completos ahora** → Fase 1 crecería 2x-3x; probable que las firmas se tengan que modificar al descubrir detalles en Fase 3 o 6 (p.ej. shape exacto de `PageResponse` del core, filtros de query dinámicos). Preferible iterar.

### D6 — Test guard con `Files.walk` + regex, sin ArchUnit

El test `CoreNoFrameworkImportsTest` recorre `src/main/java/org/poscompiler/monitor/core/` recursivamente y falla si algún `.java` contiene un `import` de un paquete prohibido. Implementación: `Files.walk(Path.of("src/main/java/.../core"))` → filtrar `.java` → leer con `Files.readString` → split por líneas → regex `^import\\s+(org\\.springframework|com\\.google|com\\.mongodb|org\\.bson|com\\.fasterxml\\.jackson|tools\\.jackson|org\\.springframework\\.data\\.mongodb|org\\.springframework\\.web|jakarta\\.servlet)\\.` → coleccionar violaciones → fallar con mensaje agregado (todas las violaciones, no solo la primera). Rationale:

- **Zero deps nuevas**: ArchUnit requeriría bump del pom y un nuevo artefacto en el Artifactory corporativo (histórico: dependencias nuevas se evalúan caso por caso contra lo que el Artifactory sirve).
- **Suficiente**: la invariante es un boolean sobre el texto de `import` de cada `.java` — regex puro lo cubre sin falsos negativos relevantes (los únicos edge cases son wildcards `import org.springframework.*` o fully-qualified usage sin `import`, ambos atípicos y detectables con el mismo regex extendido).
- **Transparente**: un test de ~60 LOC es más fácil de entender para quien revise el refactor que una declaración ArchUnit opaca.

El test se corre con el resto del `mvn test` (no requiere configuración especial). Se escribe para que falle con un mensaje enumerativo tipo:

```
CoreNoFrameworkImportsTest failed. Violations:
  src/main/java/.../core/model/PipelineRun.java:5 -> import org.springframework.stereotype.Component;
  src/main/java/.../core/port/out/PipelineRunRepositoryPort.java:3 -> import com.mongodb.client.MongoClient;
```

Alternativas descartadas:
- **ArchUnit** → nueva dependencia (riesgo de Artifactory), más complejo para una regla boolean simple.
- **Checkstyle/SpotBugs rule custom** → requiere configuración en el pom + aprendizaje de API — overkill.
- **Verificación manual** → se diluye con el tiempo; el objetivo del guard es protegerse de regresiones futuras durante Fases 2-8.

### D7 — Paquete `core/` directamente bajo `monitor/`, no bajo un subpaquete nuevo

Los nuevos paquetes son `org.poscompiler.monitor.core.{model,port.in,port.out}`. No `org.poscompiler.monitor.domain.*` ni `org.poscompiler.monitor.hex.core.*`. Rationale:

- Coincide con el plan maestro §5 (estructura de paquetes objetivo).
- `core/` es el término usado en Hexagonal Architecture / Ports and Adapters canónico.
- El spec vigente y los findings de Fase 0 ya referencian `core/` — consistencia narrativa.

## Risks / Trade-offs

| Riesgo | Mitigación |
|---|---|
| Alguien introduce accidentalmente un import prohibido en `core/` durante Fase 2-8. | El test guard `CoreNoFrameworkImportsTest` falla el build de inmediato. Es la justificación central del guard (D6). |
| El modelo del core queda desincronizado del persistente (p.ej. un campo nuevo que se añade al `@Document` en el futuro no se añade al record del core). | Fase 3 introduce los mappers `document ↔ core`; un campo olvidado en el record se detecta en los tests de round-trip. En esta Fase 1 el core se escribe isomorfo al `@Document` actual campo-por-campo; cualquier divergencia es una regresión fácil de detectar en code review. |
| Los records del core nested crecen > 200 LOC y se vuelven difíciles de navegar. | El plan maestro ya acepta esta decisión; `PipelineRun` con sub-records (`Source`, `Chunk`, `Counters`) se mantiene en un solo archivo porque son estrictamente parte del aggregate root, siguiendo el patrón del `@Document` actual. Si en el futuro los sub-records se usan solos (poco probable), se extraen a archivos separados. |
| El `IncomingMessage` del core duplica `PubSubIncomingMessage` → ~15 LOC repetidos hasta Fase 4. | Aceptable (D4). La unificación en Fase 4 es trivial: el `PubSubIncomingMessage` se elimina cuando el handler delgado hace la traducción al borde. |
| Las firmas mínimas de puertos (D5) obligan a extenderlas en Fase 3 → "churn" entre fases. | Aceptado como trade-off (D5). La alternativa (diseñar los puertos completos ahora) tiene el riesgo opuesto de inventar firmas que luego hay que cambiar. Preferible iterar con firmas pequeñas que se amplían con evidencia de call-sites reales. |
| El test guard rechaza un import "aparentemente benigno" (p.ej. `java.util.Optional` queda fuera del regex, pero algún día `com.google.common.base.Optional` podría colarse). | El regex está escrito como lista explícita de paquetes prohibidos (no "cualquier paquete no-JDK"). Si en el futuro se detecta una categoría nueva de dependencia a prohibir (p.ej. Guava), se amplía el regex en una fase posterior — por hoy la lista cubre los 7 paquetes materialmente relevantes del AGENTS.md. |
| El criterio de aceptación "174 tests sin modificación" sube a 175 (el guard es +1) — podría confundirse con "regresión silenciosa". | Documentado explícitamente en `tasks.md` sección 4 (verificación): el conteo esperado es 175 (174 existentes + 1 nuevo). El guard es la ÚNICA diferencia. |

## Migration Plan

No aplica — el change es puramente aditivo. No hay rollback necesario: revertir el change equivale a borrar los archivos nuevos bajo `core/` + `test/.../core/`. Ningún archivo existente se modifica, así que `git revert <commit>` lo deshace sin cascada.

## Open Questions

Ninguna. Las 2 decisiones materiales (scope aditivo puro vs. renombre inmediato de `@Document`; incluir test guard en Fase 1 vs. esperar Fase 8) ya fueron resueltas con el usuario antes de crear este change. Todo lo demás se deriva del plan maestro + findings de Fase 0.
