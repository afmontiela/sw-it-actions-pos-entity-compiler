# Design

## Context

Ver `proposal.md` — Why.

Estado actual relevante (snapshot al 2026-10-16):

- `pos-entity-monitor/src/main/java/` tiene **34 clases** productivas distribuidas en 8 paquetes bajo `org.poscompiler.monitor` (`pubsub/`, `events/{filestorage,orchestrator,worker/messaging}/`, `persistence/`, `persistence/model/`, `rest/`, `rest/dto/`, `rest/mapper/`, `ws/`, `health/`, `util/`).
- `pos-entity-monitor/src/test/java/` tiene **29 clases** de test (174 tests pasando + 4 Testcontainers que se saltan sin Docker).
- Los 4 handlers de `events/` ya invocan `eventWriter.append(message, LISTENER, PipelineStage.X)` con el stage como **constante fija** (p.ej. `WorkerMessagingRequestEventHandler` fija `PipelineStage.WORKER_MESSAGING_REQUEST`; no se infiere del contenido del payload). Esto es dato relevante para la Investigación 1.
- Los `@Document` viven en `persistence/model/` (`PipelineEvent`, `PipelineRun`, `PipelineItem`) y son referenciados desde: `persistence/` (writers + repos + service), `rest/mapper/` (DTOs), `rest/*Controller` (lookups directos), `ws/` (potencialmente nada — a verificar), y `test/`.
- El AGENTS.md raíz es la fuente autoritativa de las decisiones vigentes y debe consultarse ante cualquier duda interpretativa.

## Goals / Non-Goals

**Goals:**
- Producir un `findings.md` denso, factual y accionable que sirva como insumo verificable (no hearsay) para las fases 1–8 del refactor.
- Definir metodología reproducible para cada investigación: comandos exactos, interpretación de resultados, criterios de "concluyente vs. inconcluso".
- Dejar el proyecto en estado idéntico al de entrada (zero diff en `src/main` y `src/test`).

**Non-Goals:**
- NO proponer ni ejecutar ninguna refactorización concreta — eso es scope de las Fases 1–8.
- NO decidir el shape final de `UpsertSpec`/`Transition`/`DomainEventPublisherPort` — eso corresponde al `design.md` de las fases donde se introducen (Fase 2 y 5 respectivamente).
- NO auditar código fuera de `pos-entity-monitor/` — el refactor hexagonal es puramente intra-módulo.
- NO escribir findings especulativos ("probablemente", "quizás necesitemos") — todo hallazgo lleva evidencia explícita (comando ejecutado + output interpretado) o se marca como "inconcluso" con razón.

## Decisions

### D1 — Entregable único: `findings.md` dentro del change dir

`findings.md` vive en `openspec/changes/refactor-monitor-hex-00-prep/findings.md` (al lado de `proposal.md` / `design.md` / `tasks.md`), **no** en `openspec/specs/` ni en `AGENTS.md`. Es un entregable transitorio del change — después del archive queda en la carpeta de `openspec/changes/archive/YYYY-MM-DD-refactor-monitor-hex-00-prep/` como registro histórico.

Las fases 1–8 lo consumirán leyéndolo desde `openspec/changes/archive/...` una vez archivado, o desde el change dir activo mientras esté in-progress. No se promueve a `AGENTS.md` porque es información puntual del momento de la Fase 0, no una decisión arquitectónica permanente.

Alternativas consideradas y rechazadas:
- Promoverlo a `AGENTS.md`: contamina el AGENTS con detalle de inventario de tests y nombres de clases que son volátiles (cambiarán tras las fases 1–8).
- Promoverlo a `openspec/specs/`: viola el principio de que specs describen comportamiento observable del sistema; los hallazgos son metadata del código, no requisitos.
- Separarlo en 3 archivos (uno por investigación): friction innecesaria para 3 secciones cortas.

### D2 — Metodología Investigación 1: ¿necesitamos `StageClassifier`?

**Pregunta**: ¿Hay algún punto en `pos-entity-monitor/src/main/` donde el `PipelineStage` de un evento se derive del *contenido* del payload o de la *subscription-id*, en vez de ser una constante fijada por el bean handler que lo recibe?

**Procedimiento**:

1. Buscar todas las asignaciones/pasajes de `PipelineStage` en el main source:
   ```
   rg "PipelineStage\.\w+" pos-entity-monitor/src/main/java/ -n
   ```
2. Para cada ocurrencia, verificar manualmente si el valor viene de:
   - **(A) Constante hardcoded en el handler bean** (el patrón esperado — ejemplo línea 49 de `WorkerMessagingRequestEventHandler.java`).
   - **(B) Parámetro de método propagado desde (A)** (p.ej. `eventWriter.append(message, LISTENER, stage)`).
   - **(C) Resultado de un `switch`/`if` basado en payload o attributes** (el patrón problemático).
3. Buscar también usos del `PipelineListenersProperties` (configuración declarativa) para confirmar que el mapeo listener-name → handler-bean está en YAML y no en código mutable.

**Criterio de resultado**:
- Si **100% de las ocurrencias son (A) o (B)** ⇒ `StageClassifier` **NO se necesita**. El stage ya es confiable por diseño (una subscription → un handler bean → un stage fijo). Documentarlo como decisión arquitectónica para que la Fase 1 no cree un `core/service/StageClassifier.java`.
- Si **al menos una ocurrencia es (C)** ⇒ `StageClassifier` **SÍ se necesita**. Documentar cuáles son los call-sites afectados para que la Fase 1 los integre.

### D3 — Metodología Investigación 2: blast radius de `@Document`

**Pregunta**: ¿Cuántos archivos **fuera de `rest/` y `ws/`** importan directamente una clase anotada con `@Document` (`PipelineEvent`, `PipelineRun`, `PipelineItem`)? Y ¿desde dónde?

**Procedimiento**:

1. Confirmar la lista exacta de clases `@Document` del módulo:
   ```
   rg -l "^@Document" pos-entity-monitor/src/main/java/
   ```
2. Para cada clase encontrada, buscar sus imports a lo largo del código:
   ```
   rg "import org\.poscompiler\.monitor\.persistence\.model\.(PipelineEvent|PipelineRun|PipelineItem)" \
      pos-entity-monitor/src/main/java/ -l
   ```
3. Clasificar cada archivo que la importa en una de 4 categorías:
   - **(A) `persistence/*`** — esperado; es dueño del modelo Mongo hoy.
   - **(B) `rest/*` o `ws/*`** — fuera de scope de "blast radius" (ya está permitido por el plan tenerlos ahí temporalmente; los mappers de `rest/mapper/` traducirán a DTO).
   - **(C) `events/*` o `health/*` o `util/*`** — **blast radius real** (hay que tocarlos en Fases 3–7 para que consuman tipos de `core/model/` en lugar del `@Document`).
   - **(D) `MonitorApplication.java` o cualquier `*AutoConfiguration`/`*Config`** — ídem (C), con la precaución adicional de que un cambio aquí puede afectar el wiring de Spring.
4. Repetir el mismo ejercicio para `src/test/` separadamente — los tests que importan `@Document` directo necesitarán ajuste cuando los adapters Mongo encapsulen el modelo de dominio.

**Criterio de resultado**:
- Tabla de 2 columnas: `<fully-qualified-class>` → `<categoría A/B/C/D>` con conteos totales por categoría.
- Lista explícita de los archivos en categoría (C) + (D) — son los **call-sites que las fases 3–6 deben modificar**.
- Si la categoría (C)+(D) es **≤ 5 archivos**: blast radius bajo, Fase 3 cabe en un change pequeño.
- Si es **6–15 archivos**: blast radius medio, Fase 3 probablemente se divida en sub-fases.
- Si es **> 15 archivos**: blast radius alto, revisar el plan maestro antes de proceder (señal de que el modelo Mongo está más entretejido de lo que el AGENTS sugiere).

### D4 — Metodología Investigación 3: inventario de tests por capa

**Pregunta**: ¿Cómo se distribuyen las 29 clases de test (y los 174 tests individuales) por capa arquitectónica, y cuáles son candidatos a "no debe cambiar nunca" vs. "requerirá actualización de setup"?

**Procedimiento**:

1. Listar todas las clases de test:
   ```
   rg -l "@Test" pos-entity-monitor/src/test/java/ --sort path
   ```
2. Para cada clase, categorizarla en una de 6 capas (asignación por ubicación de package + nombre):
   - **Dominio puro / util** — p.ej. `TimestampNormalizer*Test`, `PubSubIncomingMessageTest`
   - **Framework Pub/Sub** — `PubSubListenerRegistrarTest`
   - **Handlers Pub/Sub** — `GcsUploadEventHandlerTest`, `ExratesOrchestratorEventHandlerTest`, los 2 de `events/worker/messaging/`
   - **Persistencia Mongo** — `MongoIndexInitializerTest`, `PipelineRunServiceBroadcastTest`, `PipelineMongoIntegrationTest`
   - **REST** — todo lo que vive en `rest/`
   - **WebSocket + health** — todo lo que vive en `ws/` y `health/`
   - **Arranque / context** — `MonitorApplicationTests`
3. Para cada clase, anotar:
   - Nº aproximado de tests (contar `@Test` + `@ParameterizedTest`).
   - Qué dependencias usa (`@MockitoSpyBean`, `@SpringBootTest`, Testcontainers, `ListAppender`, Mockito puro, etc.) — esto determina qué requiere actualización cuando movemos clases de paquete.
   - Marcadores especiales (`@Testcontainers(disabledWithoutDocker=true)`, exclusión de auto-configs).
4. Clasificar cada clase como:
   - **🔒 Invariante absoluto** — debe pasar sin modificación en TODAS las fases. Ejemplos candidatos: `PipelineChangeEventTest`, `ExternalHealthEventTest`, `PipelineRestPropertiesTest`, `PipelineWsPropertiesTest` (pin de wire-format + config). Cualquier modificación es señal de regresión.
   - **🟡 Puede requerir ajuste de setup** — la intención sigue, pero el `import` o el bean inyectado puede cambiar cuando movamos clases de paquete.
   - **🔴 Probablemente reescrito** — por ejemplo los 4 handler tests, que hoy verifican la secuencia `append → apply` con Mockito `InOrder` y pasarán a verificar la invocación a `IngestEventUseCase` (sección 7 Fase 4 del plan maestro).

**Criterio de resultado**:
- Tabla de 29 filas (una por clase de test) con 5 columnas: `clase | capa | tests | dependencias | marcador 🔒/🟡/🔴`.
- Sumatorio de tests por capa (debe sumar aproximadamente 174 + 4 Testcontainers).
- Lista explícita de los **🔒 invariantes absolutos** por nombre — las fases 1–8 citarán esta lista como "estos tests deben seguir pasando byte-exact".
- Lista explícita de los **🔴 reescribibles** y en qué fase se espera que ocurra la reescritura (ya está en el plan maestro, pero verificar coherencia).

### D5 — Qué hacer si una investigación resulta "inconclusa"

Si una investigación produce evidencia parcial o contradictoria (p.ej. 95% de ocurrencias son (A)+(B) pero 1 ocurrencia es ambigua), el `findings.md` **debe** registrarlo como "⚠ inconcluso" con:

- Qué comando/evidencia se usó.
- Qué parte quedó ambigua y por qué.
- Qué información adicional resolvería la ambigüedad (p.ej. "preguntar al autor original del commit X", "ejecutar en un entorno con Pub/Sub real").
- Cuál sería el default conservador si no se resuelve antes de la Fase 1 (p.ej. "incluir `StageClassifier` por si acaso").

NO se permite marcar una investigación como "✓ concluida" sin evidencia explícita en el mismo documento. La Fase 0 vale por la calidad de sus hallazgos; findings especulativos sin respaldo son peores que no tener findings.

## Risks / Trade-offs

- **Riesgo**: el agente que ejecute el apply podría generar hallazgos superficiales (p.ej. "sí, el blast radius es manejable", sin tabla ni evidencia). → **Mitigación**: `tasks.md` lista criterios de aceptación explícitos por hallazgo (comandos a ejecutar, formato de output esperado); la ausencia de ese formato es señal de task mal ejecutada.
- **Riesgo**: el inventario de tests queda desactualizado si alguien añade/elimina tests entre la Fase 0 y la Fase 1. → **Mitigación**: el `findings.md` incluye el número total de tests al momento de ejecutarse (174 esperados), y las fases siguientes verifican que el conteo sigue siendo consistente al arrancar; si cambió, actualizan el inventario antes de proceder.
- **Trade-off**: no promover `findings.md` a `AGENTS.md` significa que la info "¿necesitamos `StageClassifier`?" no es globalmente visible fuera del change dir. → **Aceptado**: la Fase 1 citará el finding explícitamente en su propio `design.md`, y a partir del archive del `refactor-monitor-hex-01-core-model-ports` la decisión queda documentada en la main spec si introduce un requirement nuevo. El `findings.md` es intencionalmente efímero.
