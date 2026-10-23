# Design

## Context

Ver `proposal.md` para motivación. En código, el `pos-entity-monitor` ya tiene 4 listeners activos (`gcs-upload`, `worker-parser-exrates`, `worker-messaging`, `worker-messaging-response`) montados sobre el framework genérico `org.poscompiler.monitor.pubsub.*` (intacto desde fase 1). El patrón para añadir un listener está documentado en `AGENTS.md` (sección _"Patrón para añadir nuevos listeners"_) y ha sido validado 3 veces (fases 2 y 2+). Lo nuevo de esta fase respecto a changes anteriores: hay un **rename** (breaking local) además del `ADDED` habitual, lo que arrastra un `REMOVED` en el delta spec.

Infra ya tiene identificado el tópico upstream del orchestator para `exrates` pero el nombre literal queda **fuera del repo** por decisión explícita (ver respuesta del usuario en la conversación de propuesta): sólo el nombre de la suscripción vive en el entorno vía `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`.

## Goals / Non-Goals

**Goals:**
- Cerrar el gap entre `gcs-upload` y `worker-parser-exrates-result` capturando el comando que el orchestator publica al parser.
- Desambiguar el canal del parser renombrando el listener existente para que su nombre indique dirección del evento.
- Fijar la convención simétrica `orchestrator-<entity>` ↔ `worker-parser-<entity>-result` de forma que los próximos parsers de otras entidades (prices, stores, letters, commercialhierarchy, user, ...) se añadan mecánicamente.
- Mantener el contrato log-only de todos los handlers y las garantías ACK/NACK del framework (intactas).

**Non-Goals:**
- Añadir listeners para otras entidades (prices, stores, letters, commercialhierarchy, user). Esta fase es piloto end-to-end sobre `exrates` únicamente.
- Parsear el payload del orchestator ni correlacionar comando↔resultado del parser.
- Documentar el nombre literal del tópico upstream del orchestator en el repo (explícitamente fuera; coordinado con infra).
- Tocar el framework genérico `pubsub/*` o alguno de los 3 handlers que no se renombran (`gcs-upload`, `worker-messaging`, `worker-messaging-response`).
- Añadir políticas de retry o dead-letter en código (siguen delegadas a la config server-side de cada suscripción, igual que fase 1).
- Cambiar el puerto, el endpoint de health, o cualquier cosa de configuración GCP compartida.

## Decisions

### D1. REMOVED + ADDED (sólo para el requirement del listener del parser) + MODIFIED del R1 arrastrando un scenario stale

**Decisión**: El rename del requirement **del listener del parser** se expresa como `## REMOVED Requirements` (del nombre viejo con `Reason`/`Migration`) + `## ADDED Requirements` (del nombre nuevo con el bloque completo). Para el `R1` ("El monitor arranca con configuración GCP válida y expone health") se mantiene un `## MODIFIED Requirements` que incluye los 2 scenarios nuevos (`Falta ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID` + `Falta WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID`) **y** preserva el scenario viejo `Falta WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` con una nota inline marcándolo como stale y señalando el change de limpieza que lo removerá.

**Rationale**:
- Para el requirement del listener del parser, `REMOVED + ADDED` captura honestamente que el nombre nuevo (`Listener del resultado del worker-parser para la entidad exrates`) refleja una **semántica más estrecha** (sólo el output, no todos los eventos del parser) y acompaña a un segundo requirement nuevo (`Listener del comando del orchestator...`). Los campos `Reason` / `Migration` documentan el por qué del rename y el swap de env var para el operador.
- Para el R1, el validator de OpenSpec impone dos restricciones mutuamente exclusivas que fuerzan este resultado: (a) un `MODIFIED` **no puede omitir scenarios** del current spec, y (b) un mismo requirement name **no puede aparecer en ADDED y REMOVED** a la vez. Entonces para "cambiar" el R1 hay dos salidas: dejar el scenario viejo adentro, o reescribir todo el R1 en otra capability o con otro nombre (que fragmentaría la lectura y rompería la continuidad del main spec). Elegimos lo primero.

**Alternativas consideradas y descartadas**:
- `RENAMED` para el listener del parser: perdería el matiz semántico y la ventaja del campo `Migration`.
- `REMOVED + ADDED` del R1 completo: rechazado por el validator (ADDED y REMOVED no pueden compartir nombre).
- Omitir el scenario viejo del MODIFIED del R1: rechazado por el validator (un MODIFIED replaza el bloque completo).
- Reescribir R1 como un scenario parametrizado único "Falta cualquier env var requerida": cambio semántico más grande y menos auditable que lo que este change necesita hacer; además afecta a los 6 otros scenarios que no tienen nada que ver con exrates.

**Consecuencia**: Post-archive, el main spec queda con un scenario stale (`Falta WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`) en el R1 que describe un comportamiento inexistente — Spring ya no leerá esa env var porque desaparece del `application.yml`. Se documenta como follow-up explícito al final de `tasks.md` (ver grupo 12) y en una nota inline del scenario mismo dentro del delta.

### D2. Package nuevo `events/orchestrator/` en vez de reubicar bajo `events/worker/`

**Decisión**: El nuevo handler vive en `org.poscompiler.monitor.events.orchestrator.ExratesOrchestratorEventHandler`. Se crea el package `events/orchestrator/` que convive con `events/filestorage/` y `events/worker/`.

**Rationale**: El orchestator **no es un worker** en el modelo mental del sistema productivo — es el componente que decide a cuál worker-parser despachar. Meterlo bajo `events/worker/` crearía una incoherencia conceptual (worker ≠ orchestator). El nombre del package `orchestrator` también facilita que futuros listeners sobre otros canales del orchestator (p.ej. métricas o lifecycle, si llegan a existir) tengan un hogar natural.

**Alternativa descartada**: `events/pipeline/OrchestratorEventHandler` (`pipeline` como paraguas para "coordinadores") — rechazada porque hoy sólo hay un coordinador y el nombre `pipeline` es más vago; preferimos nombrar por rol concreto.

### D3. Convención simétrica `orchestrator-<entity>` ↔ `worker-parser-<entity>-result`

**Decisión**: Para cada entidad futura se añadirán dos listeners simétricos siguiendo la convención:

| Dirección | Listener name | Env var | Package / clase |
|---|---|---|---|
| **Comando** (orchestator → parser) | `orchestrator-<entity>` | `ORCHESTRATOR_<ENTITY>_SUBSCRIPTION_ID` | `events/orchestrator/<Entity>OrchestratorEventHandler` |
| **Resultado** (parser → downstream) | `worker-parser-<entity>-result` | `WORKER_PARSER_<ENTITY>_RESULT_SUBSCRIPTION_ID` | `events/worker/parser/<Entity>ParserResultEventHandler` |

**Rationale**: El sufijo `-result` desambigua explícitamente la dirección del evento (análogo a `-response` para el canal messaging). El patrón se extiende mecánicamente: añadir `prices` significa clonar las dos entradas y los dos handlers con buscar-y-reemplazar; no requiere decidir nada más.

**Alternativas descartadas**:
- `worker-parser-<entity>-done` o `-finished` o `-completed`: el usuario eligió explícitamente `-result` (es simétrico a `-response` y suena más neutro ante éxitos y fallos — un "resultado" puede ser OK o ERROR; "done" implica éxito).
- No añadir sufijo al listener del comando (sólo `<entity>` o `parse-<entity>`): rompería la simetría visual con el canal messaging y haría más difícil razonar sobre qué listener captura qué.

### D4. BREAKING local sin backward-compat

**Decisión**: El rename rompe el `.env` local y productivo. No se añade código de compatibilidad que acepte el nombre viejo (`WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`) como alias temporal.

**Rationale**: El monitor es un servicio operacional interno con pocos deployments; coordinar el swap con infra es más simple que arrastrar código muerto. Fail-fast (`Could not resolve placeholder`) hace el swap evidente al primer arranque post-upgrade. Añadir alias sería tech-debt desde el primer día.

**Mitigación de riesgo**: El change documenta explícitamente el swap en `proposal.md` (Impact) y en `tasks.md` (grupo de smoke). El operador debe hacer dos acciones en el `.env` antes de arrancar:

```diff
- WORKER_PARSER_EXRATES_SUBSCRIPTION_ID=<nombre-sub-resultado>
+ WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID=<mismo-nombre-sub-resultado>
+ ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID=<nombre-sub-comando>
```

### D5. Extender capability existente, no crear una nueva

**Decisión**: Todo el delta vive en `openspec/specs/pos-entity-monitor/spec.md`. No se introduce una capability nueva (p.ej. `pos-entity-monitor-orchestrator`).

**Rationale**: El orchestator-listener es otro listener más dentro del mismo servicio con el mismo framework y las mismas garantías ACK/NACK. Crear una capability aparte fragmentaría una lectura naturalmente contigua. Se mantiene la regla de que `pos-entity-monitor` es la capability única que agrupa todos los listeners del servicio.

### D6. Cero cambios al framework y a los 3 handlers no renombrados

**Decisión**: El change no toca `pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/*` ni los handlers `GcsUploadEventHandler`, `WorkerMessagingEventHandler`, `WorkerMessagingResponseEventHandler`. Tampoco toca `pom.xml` raíz ni `pos-entity-monitor/pom.xml`.

**Rationale**: Es exactamente lo mismo que se afirmó en los 3 changes previos de fase 2+. Mantener el framework estable es parte del contrato del patrón: añadir un listener nunca debe requerir tocar `pubsub/*`. Si en algún momento se necesita, es señal de reabrir la fase que lo definió.

**Verificación propuesta**: `git diff --stat` tras implementar debe listar sólo (a) el nuevo handler + su test, (b) el handler renombrado + su test renombrado, (c) `application.yml`, (d) `.env.example`, (e) `MonitorApplicationTests.java`, (f) `AGENTS.md`.

## Risks / Trade-offs

- [El operador olvida renombrar la env var y arranca con la vieja] → **Mitigación**: fail-fast de Spring. El monitor muere con `Could not resolve placeholder 'WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID'` al segundo de arrancar; el log del shell lo deja clarísimo. El `AGENTS.md` también documenta el swap paso-a-paso tras este change.

- [La suscripción productiva del "comando orchestator" no existe aún cuando se despliega el monitor] → **Mitigación**: por diseño, Spring falla al arranque si cualquiera de las 7 env vars no resuelve, pero una env var seteada apuntando a una sub inexistente **sí deja arrancar** al monitor; el `Subscriber` fallará asincrónicamente cuando intente conectar (log WARN desde el starter de GCP, sin bloquear al resto). Coordinamos con infra para que la sub exista antes del rollout (tarea 9.1 del plan).

- [Infra crea el nombre del tópico upstream con otro naming que luego hay que reflejar en el repo] → **Mitigación**: por decisión explícita (ver proposal), el nombre literal del tópico **no vive en el repo**. Sólo vive la env var que apunta a la sub. Si infra cambia el nombre del tópico, se recrea la sub con el mismo o nuevo nombre y se actualiza el `.env` sin tocar código.

- [El patrón `orchestrator-<entity>` sugiere que necesitamos N listeners nuevos para las otras entidades] → **Mitigación**: proposición explícita en non-goals. Sólo `exrates` es piloto en este change. Las demás entidades vendrán en changes posteriores siguiendo exactamente el mismo patrón; añadir una nueva será mecánico (hay 5 handlers de ejemplo).

- [El rename arrastra un `REMOVED` en el delta y eso es poco familiar comparado con los changes previos (que sólo usaban ADDED + MODIFIED)] → **Mitigación**: el `## REMOVED Requirements` lleva `Reason` + `Migration` explícitos (como manda la guía del schema), y los 2 `## ADDED Requirements` complementan la narrativa. El sync del `/opsx-archive` sabe eliminar el requirement viejo del main spec e insertar los nuevos.

- [Durante el apply, los test renombrados pueden perder su historial Git si el rename no se hace con `git mv`] → **Mitigación**: tareas 2.1 (nuevo handler) y 3.2 (rename handler) usan `git mv` explícitamente en las notas de verificación. Lo mismo para el test suite renombrado.

## Migration Plan

1. Infra crea la suscripción nueva sobre el tópico de comandos del orchestator para `exrates` y nos pasa el nombre. **Prerequisito** para el smoke contra GCP real.
2. Implementar el change (fase apply): cambios estrictamente dentro de `pos-entity-monitor/` + `AGENTS.md`. Build + tests locales (mock) pasan sin tocar GCP.
3. Operador actualiza `.env` local haciendo el swap documentado (D4). Verifica fail-fast quitando una env var cualquiera.
4. Smoke real contra GCP (coordinado con infra): verificar los 5 `Started listener name=...` logs al arranque, publicar un comando real al tópico del orchestator y observar la línea `orchestrator-exrates event: ...`.
5. Deploy productivo: coordinar con el equipo de infra para que el env de producción también haga el swap antes del rollout.

**Rollback**: revertir el commit del change. El `.env` tendría que revertirse también (renombrar `WORKER_PARSER_EXRATES_RESULT_SUBSCRIPTION_ID` → `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`, y quitar `ORCHESTRATOR_EXRATES_SUBSCRIPTION_ID`). La suscripción productiva del orchestator queda huérfana pero inofensiva (nadie la consume si el monitor rollback-eado no la referencia).

## Open Questions

Ninguna que impida avanzar. El nombre literal del tópico upstream del orchestator se refinará cuando infra lo confirme, pero por decisión explícita no afecta ni al código ni a los specs (D4 + mitigación de risk #3).

## Follow-ups

- **Limpieza del scenario stale `Falta WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`** (ver D1): tras archivar este change, abrir un change mínimo (`cleanup-monitor-stale-exrates-parser-scenario` o similar) que haga `REMOVED` del R1 completo + `ADDED` de un R1 nuevo con los 8 scenarios reales (sin el stale). Al no haber otro change en vuelo tocando R1, ese `REMOVED + ADDED` del R1 pasará el validator sin conflicto. Alternativamente, editar el main spec directamente con la convención `openspec validate` sigue aceptando (sync inline manual), aunque es menos auditable.
