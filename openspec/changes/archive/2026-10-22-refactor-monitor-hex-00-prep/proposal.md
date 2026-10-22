# Proposal

## Why

El módulo `pos-entity-monitor` tiene una god class (`PipelineRunService`, ~443 LOC) que mezcla dominio puro (switch de stage, reglas de transición), parsing técnico (XML/JSON), persistencia Mongo (construcción de `Query`/`Update` en línea) y notificación outbound (llamadas directas al `PipelineChangeBroadcaster`). El plan de refactorización hexagonal (ver `refactor-hexagonal-pos-entity-monitor.md` en la raíz del repo) está troceado en 9 fases (`00-prep` → `08-cleanup-verify`), cada una pensada como un `openspec change` independiente.

Antes de ejecutar la Fase 1 (crear `core/model` y `core/port`) necesitamos **tres hallazgos factuales** para dimensionar correctamente las fases 1–8 sin diseñar sobre asunciones:

1. **¿Es necesario un `StageClassifier` nuevo?** El plan maestro (sección 6.4) deriva de un hallazgo del sistema productivo *upstream* ("no confiar en nombres de topic/handler para clasificar el tipo de evento"). Hay que verificar si ese problema aplica al *propio* código del monitor — si cada handler ya fija su stage explícitamente, no se necesita un clasificador nuevo y la Fase 1 queda más pequeña.
2. **¿Cuál es el blast radius de los `@Document`?** Antes de introducir el mapper `core ↔ document` necesitamos saber desde cuántos puntos (fuera de `rest/` y `ws/`) se importa directamente una clase anotada con `@Document`. Ese número determina cuántos call-sites hay que tocar en las Fases 3–6.
3. **¿Cómo se distribuyen los 174 tests actuales por capa?** El plan establece que ninguna fase avanza con tests rotos. Necesitamos un inventario categorizado (dominio / persistencia / REST / WS / health / arranque) para usarlo como **checklist de regresión por fase** — qué tests debe seguir pasando cada fase sin modificación, y qué tests probablemente requieran actualización de setup.

Esta Fase 0 es puramente diagnóstica (sin tocar `src/main`) y entrega un documento corto de hallazgos como insumo para proponer la Fase 1.

## What Changes

- Agregar al change un `findings.md` con los 3 hallazgos documentados, en formato denso y accionable para que la Fase 1 (y las siguientes) puedan referenciarlo sin re-investigar.
- NO se agrega, modifica ni elimina ningún archivo bajo `pos-entity-monitor/src/main/`.
- NO se agrega, modifica ni elimina ningún test bajo `pos-entity-monitor/src/test/`.
- NO se agrega, modifica ni elimina ningún archivo bajo `pos-entity-monitor-ui/` ni `entity-compiler/`.
- NO se cambia ningún archivo de configuración (`application.yml`, `.env.example`, `pom.xml`).

## Capabilities

### New Capabilities

Ninguna. Esta Fase 0 es puramente diagnóstica — no introduce ni modifica comportamiento observable del sistema (REST, WS, Mongo schema, Pub/Sub consumption, env vars). Por eso el `.openspec.yaml` declara `skip_specs: true`.

### Modified Capabilities

Ninguna. Las especificaciones existentes (`openspec/specs/pos-entity-monitor/spec.md` con sus 28 requirements) no se tocan en esta fase.

## Impact

- **Código productivo**: cero. Esta fase no toca `src/main` ni `src/test`.
- **Documentación generada**: un único `findings.md` dentro del propio directorio del change (`openspec/changes/refactor-monitor-hex-00-prep/findings.md`). Es un entregable interno del change — no se promueve a `AGENTS.md` ni a `openspec/specs/` porque es insumo transitorio para las siguientes fases.
- **Fases dependientes** (01–08 del refactor): consumirán `findings.md` como insumo factual. En particular:
  - Fase 1 (`refactor-monitor-hex-01-core-model-ports`) decidirá a partir del hallazgo #1 si incluye o no un `StageClassifier` en `core/service/`.
  - Fases 3, 4, 6 (adaptadores Mongo + handlers delgados + queries REST tipadas) usarán el hallazgo #2 para dimensionar sus propios `tasks.md`.
  - Todas las fases usarán el hallazgo #3 como checklist de regresión.
- **Dependencias externas**: ninguna. No se añade ni se bumpea ninguna dependencia Maven, ni variable de entorno, ni suscripción de Pub/Sub.
- **Riesgo**: mínimo — es inspección read-only sobre un módulo ya en producción. El único riesgo real sería que los hallazgos sean superficiales o incompletos, lo cual se mitiga por los criterios de aceptación explícitos en `tasks.md`.
