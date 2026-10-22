# Proposal

## Why

El refactor hexagonal del módulo `pos-entity-monitor` (plan maestro `refactor-hexagonal-pos-entity-monitor.md`, Fase 1) requiere un paquete `core/` que contenga el modelo de dominio y los puertos de entrada/salida, **sin ninguna dependencia de Spring, Mongo, GCP Pub/Sub, Jackson, HTTP, ni WebSocket**. Hoy el modelo de dominio vive mezclado con la persistencia (`persistence/model/*.java` tiene las clases `@Document` directamente), y los puertos simplemente no existen — los handlers consumen `PipelineEventWriter` + `PipelineRunService` concretos, los controllers REST consumen `MongoTemplate` + repositorios directamente. Esta fase crea el **esqueleto estructural** sobre el que las fases 2-7 van migrando lógica de forma incremental.

El change es puramente aditivo: los findings de `refactor-monitor-hex-00-prep` cerraron las 3 preguntas abiertas (no se necesita `StageClassifier`, blast radius es bajo = 4 archivos C+D, 22/28 tests son 🔒/🟡 con semántica estable). Fase 1 no toca ninguno de los 15 archivos de `src/main` que importan `@Document`; sólo agrega tipos nuevos en paquetes nuevos que nadie usa todavía. El criterio de aceptación es que los 174 tests sigan pasando sin modificación.

## What Changes

- **Crear paquete `core/model/`** con tipos de dominio puros (records inmutables, Java 21):
  - `PipelineStage` (enum, copia del actual sin dependencia de framework)
  - `PipelineRunStatus` (enum top-level, antes nested en `PipelineRun.Status`)
  - `PipelineItemStatus` (enum top-level, antes nested en `PipelineItem.Status`)
  - `PipelineRun` (record con sub-records `Source`, `Chunk`, `Counters` nested)
  - `PipelineItem` (record con sub-records `Parsed`, `Response` nested)
  - `PipelineEvent` (record; `id` como `String` hex, no `ObjectId`)
  - `IncomingMessage` (record; abstracción del mensaje entrante sin dependencia de GCP, con método `payloadAsUtf8()` que replica la semántica del `PubSubIncomingMessage` actual — UTF-8 lossless + hex fallback)
- **Crear paquete `core/port/in/`** con interfaces de casos de uso:
  - `IngestEventUseCase` (firma `void ingest(IncomingMessage, String listener, PipelineStage)`)
  - `QueryPipelineRunUseCase` (firmas mínimas: `findById`, listado paginado con filtros)
  - `QueryPipelineItemUseCase` (firmas mínimas: `findById`, listado por run)
  - `QueryPipelineEventUseCase` (firmas mínimas: `findById`, listado filtrado)
- **Crear paquete `core/port/out/`** con interfaces de salida (puertos a implementar por adapters en fases futuras):
  - `PipelineEventRepositoryPort` (append idempotente + findById)
  - `PipelineRunRepositoryPort` (upsert + findById + query dinámico)
  - `PipelineItemRepositoryPort` (upsert + findById + query por run)
  - `DomainEventPublisherPort` (3 métodos: `runChanged`, `itemChanged`, `externalHealthChanged`)
- **Crear test guard arquitectónico** (`core/CoreNoFrameworkImportsTest.java`) que falla si cualquier `.java` bajo `src/main/java/.../core/` importa paquetes prohibidos (`org.springframework.*`, `com.google.*`, `com.mongodb.*`, `org.bson.*`, `com.fasterxml.jackson.*`, `tools.jackson.*`, `org.springframework.data.mongodb.*`, `org.springframework.web.*`, `jakarta.servlet.*`). Es un unit test puro (`Files.walk` + regex), sin ArchUnit (no está en el pom corporativo).
- **Nada se cablea**: los tipos nuevos son archivos huérfanos — no son `@Component`, no se inyectan en ningún sitio, ningún archivo existente los importa. El código productivo sigue funcionando byte-exact.

**NO en esta fase** (quedan explícitas para fases siguientes):
- Renombrar `@Document class PipelineRun` → `PipelineRunDocument` (Fase 3).
- Mover `persistence/model/*.java` → `infra/mongo/document/*.java` (Fase 3).
- Escribir mappers con lógica real `core ↔ document` (Fase 3).
- Mover la lógica de `PipelineRunService` a `PipelineProjection` (Fase 2).
- Cablear cualquier `UseCase` o `Port` a un bean concreto (Fases 2-7).
- Añadir el `StageClassifier` del plan maestro §6.4 (findings §1 cerró esto como **no se necesita**).

## Capabilities

### New Capabilities
(Ninguna. Esta fase es puramente estructural interna: añade tipos Java nuevos sin cablear nada, sin cambiar ningún contrato observable del sistema — REST, WebSocket, schema Mongo, env vars, logs. Zero deltas en el spec vigente de `pos-entity-monitor`.)

### Modified Capabilities
(Ninguna.)

El change declara `skip_specs: true` en su `.openspec.yaml`, coherente con `refactor-monitor-hex-00-prep` (otro cambio puramente aditivo sin impacto observable). El guard arquitectónico "nada en `core/` importa X" se formalizará como requirement del spec en la Fase 8 (`refactor-monitor-hex-08-cleanup-verify`), cuando el refactor termine y la verificación cubra todo el paquete `core/` ya poblado — adelantarlo ahora, con `core/` sólo conteniendo los esqueletos de esta fase, sería un requirement de observación parcial.

## Impact

- **Código afectado en `src/main/java/`**: ningún archivo existente se modifica. Se agregan ~15 archivos nuevos bajo `pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/{model,port/in,port/out}/`.
- **Código afectado en `src/test/java/`**: ningún test existente se modifica. Se agrega 1 archivo nuevo: `pos-entity-monitor/src/test/java/org/poscompiler/monitor/core/CoreNoFrameworkImportsTest.java` (test guard arquitectónico).
- **APIs externas**: cero cambios. REST, WebSocket y schema Mongo quedan byte-exact.
- **Dependencias**: cero bumps. Todo lo nuevo usa JDK 21 puro + JUnit 5 (ya en el pom). No se introduce ArchUnit ni ninguna librería nueva.
- **Build**: `mvn -pl pos-entity-monitor -am clean package` sigue en verde; el conteo de tests crece de 174 a 175 (el test guard es +1).
- **Env vars**: cero cambios. Las 7 fail-fast + 5 opcionales permanecen idénticas.
- **AGENTS.md**: cero cambios en esta fase. Se actualizará en la Fase 8 cuando el refactor completo esté verificado, reflejando la nueva estructura de paquetes como un bloque único coherente (no incremental).

## Verificación

Resultados numéricos de las 5 verificaciones integrales del Grupo 6 de `tasks.md` (ejecutadas al cierre de la implementación):

- **6.1 Build + tests** (sin Docker): `mvn -pl pos-entity-monitor -am clean package "-Dtest=!PipelineMongoIntegrationTest"` → `Tests run: 175, Failures: 0, Errors: 0, Skipped: 0` + `BUILD SUCCESS`. El conteo esperado 175 (= 174 existentes + 1 nuevo `CoreNoFrameworkImportsTest`) se cumple byte-exact. Los 9 tests de `PipelineMongoIntegrationTest` se saltan explícitamente por no haber Docker local.
- **6.2 git status**: `git status --short pos-entity-monitor/` reporta exclusivamente 2 directorios nuevos (prefix `??`): `pos-entity-monitor/src/main/java/.../core/` y `pos-entity-monitor/src/test/java/.../core/`. Cero archivos modificados (ningún prefix `M`). Criterio "puramente aditivo" cumplido.
- **6.3 Imports del core**: `rg -c "^import" pos-entity-monitor/src/main/java/org/poscompiler/monitor/core/ -g "*.java"` reporta **29 imports totales** en los 12 archivos no-enum (los 3 enums `PipelineStage`, `PipelineRunStatus`, `PipelineItemStatus` tienen 0 imports y no aparecen en el output de `rg -c`, confirmando que son archivos puros sin dependencias). Muy por debajo del threshold de 50 fijado en 6.3. Desglose: 7 en `IncomingMessage` (JDK charset/time), 2-3 cada uno en los 4 model con tipos no-primitivos, 1-2 cada uno en los 8 puertos.
- **6.4 OpenSpec validate --strict**:
  ```
  > npx openspec validate refactor-monitor-hex-01-core-model --strict
  Change 'refactor-monitor-hex-01-core-model' is valid
  ℹ [INFO] file: skip_specs is set in .openspec.yaml: change declares no spec-level behavior changes, zero deltas accepted
  ```
  El INFO sobre `skip_specs: true` es la declaración intencional (change puramente aditivo estructural, cero deltas en specs), coherente con la Fase 0.
- **6.5 git diff tracked**: `git diff --stat pos-entity-monitor/src/` → output vacío. Combinado con 6.2 confirma que ni un solo archivo trackeado fue modificado durante esta fase.

**Hallazgo adicional**: el test guard `CoreNoFrameworkImportsTest` se validó end-to-end introduciendo temporalmente `import org.springframework.stereotype.Component;` en `core/model/PipelineStage.java`, confirmando que el test falla con el mensaje enumerativo esperado (`CoreNoFrameworkImportsTest failed. Violations:\n  src\main\java\...\PipelineStage.java:3 -> import org.springframework.stereotype.Component;`), y revirtiendo. El guard protege el `core/` para TODO el refactor restante (Fases 2-8).
