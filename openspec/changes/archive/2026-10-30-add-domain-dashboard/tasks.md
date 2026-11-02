# Tasks: add-domain-dashboard

## 1. Modelos Core, Catálogo de Dominios y Agregación MongoDB (`liverflow-backend`)

- [x] 1.1 Crear en `org.poscompiler.liverflow.shared.core.model` los records puros `DomainDefinition`, `DomainRunCounters`, `DomainSummary` y `EntityStatusCount` sin imports de frameworks externos, verificando que `CoreNoFrameworkImportsTest` pase
- [x] 1.2 Extender `PipelineRunRepositoryPort` con `List<EntityStatusCount> countRunsByEntityAndStatus()`, implementarlo en `MongoPipelineRunRepositoryAdapter` mediante agregación `$group` por `{entity, status}`, y añadir el índice compuesto `{entity: 1, status: 1}` en `MongoIndexInitializer`, verificando que compile sin errores
- [x] 1.3 Añadir en `liverflow-backend/src/main/resources/application.yml` la sección `monitor.domains.servicios-retail` (`name: "Servicios Retail"`, `default-domain: true`, `entities: [exrates, exchangerate, user, store, commercialhierarchy, letters, employee, subbrand]`, `endpoints: [estate-manager]`) y exponer el bean `List<DomainDefinition>` desde una clase de configuración fuera de `core/` y `application/`, verificando el arranque del contexto Spring
- [x] 1.4 Crear el puerto de entrada `QueryDomainSummariesUseCase` en `query/core/port/in/` y su implementación `QueryDomainSummaryService` en `query/application/` con la resolución `entity` → `domainId` (case-insensitive + fallback a `defaultDomain`) y el mapeo de estados a `inProgress` (`UPLOADED`, `DISPATCHED`, `IN_PROGRESS`), `completed` (`COMPLETED`) y `failed` (`PARTIAL`, `STALLED`), verificando que `ApplicationFrameworkWhitelistTest` y `QueryFeatureBoundaryTest` pasen
- [x] 1.5 Crear tests unitarios y de integración para `QueryDomainSummaryService` y `MongoPipelineRunRepositoryAdapter.countRunsByEntityAndStatus()` (incluyendo runs con `entity` mapeada, `entity = null`, `entity` desconocida y colección vacía) y verificar que pasen con `mvn -pl liverflow-backend test`

## 2. Endpoint REST `GET /api/pipeline/domains` (`liverflow-backend`)

- [x] 2.1 Crear en `org.poscompiler.liverflow.query.rest` el DTO `DomainSummaryResponse` (con `DomainCountersDto`) y el controlador `PipelineDomainsController` que expone `GET /api/pipeline/domains` devolviendo HTTP 200 con la lista de dominios y sus contadores
- [x] 2.2 Añadir `PipelineDomainsControllerTest` verificando el contrato JSON de `GET /api/pipeline/domains` (incluyendo estado con múltiples runs y estado vacío) y que los contratos REST/WS existentes no cambien, ejecutando `mvn -pl liverflow-backend test`
- [x] 2.3 Documentar el nuevo endpoint `GET /api/pipeline/domains` y la configuración `monitor.domains.*` en `AGENTS.md`, verificando que la documentación refleje fielmente el shape implementado

## 3. Agregación de Salud por Dominio y Cliente RTK Query (`liverflow-ui`)

- [x] 3.1 Añadir en `liverflow-ui/src/api/types.ts` y `liverflow-ui/src/api/apiSlice.ts` los tipos `DomainSummaryDto` y `DomainCountersDto` junto con el endpoint `getDomains` (`GET /api/pipeline/domains`, `providesTags: [{ type: "Run", id: "LIST" }]`) y su hook `useGetDomainsQuery`, verificando que `tsc -b` compile sin errores
- [x] 3.2 Crear en `liverflow-ui/src/features/externalHealth/domainHealth.ts` la función pura `aggregateDomainHealth(endpointNames, endpointsMap, hasReceivedSnapshot)` que implementa la regla worst-wins (`DOWN` si alguno está `DOWN`, `UNKNOWN` si falta snapshot / sin endpoints / alguno `UNKNOWN`, `UP` si todos están `UP`)
- [x] 3.3 Crear tests unitarios en `liverflow-ui/src/features/externalHealth/__tests__/domainHealth.test.ts` cubriendo todas las combinaciones de salud por dominio (`UP`, `DOWN`, `UNKNOWN`, lista vacía, antes del snapshot) y verificar que pasen con `npm test`

## 4. Dashboard de Cards de Dominio en `/` y Vista Específica de Dominio `/domains/:domainId` (`liverflow-ui`)

- [x] 4.1 Implementar `DomainCard`, `DomainDetailPage` y actualizar `liverflow-ui/src/app/HomePage.tsx` y `liverflow-ui/src/app/routes.tsx` para mostrar en `/` la card clicable del dominio `"Servicios Retail"` (sin contadores ni badge de salud) que al dar clic abre `/domains/servicios-retail` con las 2 cards operativas del dominio (`"Ingesta Manual"` → `/ingestion` y `"Monitoreo"` → `/monitoring`)
- [x] 4.2 Actualizar tests en `liverflow-ui/src/app/__tests__/HomePage.test.tsx` verificando el renderizado limpio de la card de `"Servicios Retail"` en `/` con su enlace a `/domains/servicios-retail`, y la vista `DomainDetailPage` con sus 2 cards operativas (`/ingestion` y `/monitoring`) + 404 para dominios inexistentes, ejecutando `npm test` y `npm run build`
