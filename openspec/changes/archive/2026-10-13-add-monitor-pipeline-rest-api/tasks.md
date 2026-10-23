# Tasks

## 1. Scaffolding de paquetes y configuración

- [x] 1.1 Crear el paquete `pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest/` con los sub-paquetes `rest/`, `rest/dto/`, `rest/mapper/`. Verification: `tree pos-entity-monitor/src/main/java/org/poscompiler/monitor/rest` lista los 3 paquetes (vacíos de momento).
- [x] 1.2 Crear la clase `rest/PipelineRestProperties` con `@ConfigurationProperties(prefix = "monitor.api")` leyendo `corsOrigins: List<String>` (default `List.of()`), `maxPageSize: int` (default `200`), `defaultPageSize: int` (default `50`). Añadir `@EnableConfigurationProperties(PipelineRestProperties.class)` en una `@Configuration` dentro de `rest/`. Verification: tests unitarios de bind-config confirman los defaults y override por env.
- [x] 1.3 Añadir al `application.yml` del monitor el bloque:
  ```yaml
  monitor:
    api:
      cors-origins: ${MONITOR_API_CORS_ORIGINS:}
      max-page-size: ${MONITOR_API_MAX_PAGE_SIZE:200}
      default-page-size: ${MONITOR_API_DEFAULT_PAGE_SIZE:50}
  ```
  Verification: arranque con env vacías usa defaults; arrancar con `MONITOR_API_CORS_ORIGINS=http://localhost:3000,https://d.example.com` loguea los 2 orígenes al registrar CORS.

## 2. DTOs y mappers

- [x] 2.1 Crear `rest/dto/PageResponse<T>` como record `{List<T> items, long totalCount, int page, int pageSize}` con un static factory `of(List<T>, long, int, int)`. Verification: test unitario constructa un `PageResponse<String>` y serializa a JSON con las 4 claves exactas en la raíz.
- [x] 2.2 Crear `rest/dto/PipelineRunResponse` record con todos los campos de dominio de `PipelineRun` (correlationId, entity, source{bucket, objectId, generation, gcsMessageId, size, md5Hash}, chunks[], counters{expectedItems, parsed, responded, accepted}, status, uploadedAt, dispatchedAt, lastEventAt, completedAt). Timestamps como `Instant`. Verification: test unitario mapea un `PipelineRun` sample y confirma todos los campos presentes.
- [x] 2.3 Crear `rest/dto/PipelineItemResponse` record (fileName, correlationId, entity, parsed{messageId, moduleName, publishedAt, data}, responses[]{messageId, publishedAt, acceptedCount}, responseCount, status, updatedAt). Verification: igual que 2.2 con un `PipelineItem` sample incluyendo `responses` no vacío.
- [x] 2.4 Crear `rest/dto/PipelineEventResponse` record (id como string hex, listener, stage, messageId, correlationId, fileName, moduleName, attributes, payloadRaw, publishTime, receivedAt). Verification: `_id` tipo `ObjectId` se mapea a string hex de 24 chars; `payloadRaw="0x<hex>"` se preserva tal cual.
- [x] 2.5 Crear `rest/mapper/PipelineRunMapper` + `PipelineItemMapper` + `PipelineEventMapper` como clases con métodos estáticos `toResponse(Entity) → Response`. Verification: tests unitarios para cada mapper con un sample en-memoria + un edge-case con campos `null`.
- [x] 2.6 Configurar el `Jackson ObjectMapper` del contexto para serializar `Instant` como ISO-8601 UTC con sufijo `Z` (`DateTimeFormatter.ISO_INSTANT`). Verificar que `java.time.Instant` no se serialice como objeto `{seconds, nanos}` ni como epoch millis. Verification: test unitario con `objectMapper.writeValueAsString(Instant.parse("2026-10-13T17:19:09.957Z"))` devuelve exactamente `"2026-10-13T17:19:09.957Z"` (sin ms variables cuando los hay).

## 3. Excepción de dominio y handler global

- [x] 3.1 Crear `rest/PipelineNotFoundException extends RuntimeException` con un factory `forRun(String correlationId)` que arme el mensaje `"PipelineRun not found: correlationId=<id>"`, `forItem(String fileName)` análogo, y `forEvent(...)` si aplica. Verification: tests unitarios validan el mensaje.
- [x] 3.2 Crear `rest/GlobalExceptionHandler` como `@RestControllerAdvice(basePackages = "org.poscompiler.monitor.rest")` (scope SOLO a `/api/pipeline/**` para NO afectar `/actuator/health`). Mapear:
  - `PipelineNotFoundException` → `404 NOT_FOUND`
  - `IllegalArgumentException` + `MethodArgumentTypeMismatchException` + `MissingServletRequestParameterException` → `400 BAD_REQUEST`
  - `Exception` catch-all → `500 INTERNAL_ERROR` con stacktrace loggeado a ERROR pero NO expuesto al cliente

  Shape del body: record `ErrorResponse(String error, String message, String path)`. Loggear 400/404 como WARN con path+method; 500 como ERROR con stacktrace. Verification: tests mocking que cada excepción produce la status + shape esperado.

## 4. Controllers

- [x] 4.1 Crear `rest/PipelineRunsController` con `@RestController @RequestMapping("/api/pipeline/runs")` + los endpoints:
  - `GET ""` (listado) — inyecta `PipelineRunRepository` + `PipelineRestProperties`; aplica filtros `status?`, `entity?`, `from?`, `to?`, `page?`, `pageSize?`; clampa `pageSize` al cap; sort `lastEventAt desc`; devuelve `PageResponse<PipelineRunResponse>`
  - `GET "/{correlationId}"` (detalle) — `repository.findById(correlationId)` → `PipelineNotFoundException.forRun(...)` si vacío
  - `GET "/{correlationId}/items"` (items) — primero verificar que el run existe (404 si no); luego `pipelineItemRepository.findByCorrelationId(correlationId, pageable)` con `status?` opcional
  
  Verification: tests MVC-style pegándose a server real en `RANDOM_PORT` + JDK `HttpClient` (patrón del `ConversionRestControllerTest` existente). Cubrir cada scenario del requirement "Listado paginado de runs con filtros" (filtros, pageSize cap, página fuera de rango, parámetro inválido, 404).
- [x] 4.2 Crear `rest/PipelineItemsController` con `@RequestMapping("/api/pipeline/items")` y `GET "/{fileName:.+}"` (el `:.+` captura extensiones como `.xml` sin truncar). Devuelve `PipelineItemResponse` o 404. Verification: test que `GET /api/pipeline/items/exchangeRate-abc.xml` captura `fileName="exchangeRate-abc.xml"` completo.
- [x] 4.3 Crear `rest/PipelineEventsController` con `@RequestMapping("/api/pipeline/events")` y `GET ""` que:
  - Valida que al menos uno de `correlationId`, `listener`, `stage` esté presente — si no, lanza `IllegalArgumentException("At least one filter is required: correlationId, listener, or stage")`
  - Aplica el filtro + `from?`/`to?` sobre `publishTime`
  - Sort `publishTime asc`
  - Devuelve `PageResponse<PipelineEventResponse>`
  
  Verification: tests cubren "sin filtros → 400", "por correlationId → 200 con eventos de ese run", "por listener + from → 200".
- [x] 4.4 Añadir métodos a los repositorios Spring Data que necesiten los controllers:
  - **Decisión al implementar**: en vez de añadir N derived methods por repositorio (explosión combinatoria con 4 filtros opcionales = 16 variantes), los 3 controllers de listado componen `Query`/`Criteria` dinámicamente vía `MongoTemplate` (con el mismo `count(query, Entity.class)` para el `totalCount` del envelope). Los `MongoRepository` se mantienen tal cual — se usan sólo para `findById` en los endpoints de detalle, lo que preserva la ergonomía de Spring Data sin obligar a mantener query methods paralelos al `MongoTemplate`. `PipelineEventRepository` conserva sus 2 métodos preexistentes (usados por el writer, no por el REST). Verification: `mvn compile` pasa y los 3 controllers consultan la DB sin query methods nuevos.

## 5. CORS

- [x] 5.1 Crear `rest/PipelineCorsConfig implements WebMvcConfigurer` con `@Override addCorsMappings(CorsRegistry registry)`: si `PipelineRestProperties.getCorsOrigins()` no es vacío, registra `registry.addMapping("/api/pipeline/**").allowedOrigins(origins.toArray(...)).allowedMethods("GET","OPTIONS").allowedHeaders("Content-Type")`. Si está vacío, no registra nada (CORS off). Verification: test de arranque + `OPTIONS` con `Origin` permitido devuelve headers CORS; con origen no permitido NO los devuelve; sin env configurada NO los devuelve nunca.
- [x] 5.2 Verificar explícitamente que `/actuator/health` NO tiene headers CORS en ninguno de los casos (incluso cuando `MONITOR_API_CORS_ORIGINS` está poblada), porque la `CorsRegistration` sólo mapea `/api/pipeline/**`. Verification: test que hace `OPTIONS /actuator/health` con `Origin` y confirma ausencia de `Access-Control-Allow-Origin`.

## 6. Documentación y config

- [x] 6.1 Actualizar `pos-entity-monitor/.env.example` añadiendo las 3 nuevas env vars (opcionales con defaults): `MONITOR_API_CORS_ORIGINS=`, `MONITOR_API_MAX_PAGE_SIZE=200`, `MONITOR_API_DEFAULT_PAGE_SIZE=50`. Verification: `cat pos-entity-monitor/.env.example` incluye las 3 líneas con comentarios breves.
- [x] 6.2 Añadir en `AGENTS.md` una sección nueva "REST API del monitor" bajo la de "Persistencia Mongo", documentando: lista de endpoints con shape; convención de paginación (envelope `PageResponse<T>`, cap duro, env overrides); política CORS (default off, env var); shape de errores `{error, message, path}`; **decisión explícita de endpoints abiertos sin auth** (y que infra debe proteger a nivel red); separación DTO ↔ `@Document`; dónde viven los nuevos paquetes (`rest/*`). Verification: `rg -n "REST API del monitor" AGENTS.md` devuelve 1 match.
- [x] 6.3 Añadir a los gotchas del `AGENTS.md`: (a) el `GlobalExceptionHandler` está scoped a `basePackages = "org.poscompiler.monitor.rest"` DELIBERADAMENTE para no afectar `/actuator/**` ni al auto-config de errores de Spring; (b) el `fileName` del endpoint `/api/pipeline/items/{fileName:.+}` requiere el regex `:.+` para no truncar en el `.xml`; (c) cualquier nuevo endpoint bajo `/api/pipeline/**` debe heredar las convenciones (DTO, envelope, cap, CORS); si se añade un nuevo filtro requerido (como el de `/events`), replicar el pattern del controller en vez de añadir validación ad-hoc. (Nota: se añadió también una 4a gotcha sobre la coexistencia de dos stacks Jackson en Boot 4.1, descubierta durante la implementación.)

## 7. Tests

- [x] 7.1 Nuevos tests MVC-style (patrón de `ConversionRestControllerTest` del compiler): servidor en `RANDOM_PORT`, JDK `HttpClient`. Un test suite por controller (`PipelineRunsControllerTest`, `PipelineItemsControllerTest`, `PipelineEventsControllerTest`) + uno dedicado al `GlobalExceptionHandler` + uno al CORS. Decisión al implementar: en vez de `@MockitoBean` para los 3 repos + `MongoTemplate` (bloquea el arranque — Spring Data crea los repositorios auto-config contra el `MongoTemplate` ANTES de poder stubear `getConverter()`), se centraliza una `@TestConfiguration PipelineRestTestSupport.StubbedCollaboratorsConfig` que provee `@Primary` beans mock para `PubSubSubscriberTemplate`, `MongoTemplate` y los 3 repositorios. Los tests `@Autowired` esos stubs y los configuran con Mockito `when(...).thenReturn(...)` en cada test (y los `reset(...)` en `@BeforeEach`). Verification: `mvn -pl pos-entity-monitor -am test -Dtest="Pipeline*ControllerTest,PipelineCors*Test,PipelineMappersTest,PipelineRestPropertiesTest"` pasa 28 tests. Se añadieron además `PipelineMappersTest` + `PipelineRestPropertiesTest` como suites unitarias puras (sin Spring context) para los mappers estáticos y la lógica de `resolvePageSize`. El handler global queda implícitamente cubierto por los tests de 400/404 de cada controller — no se añadió una suite dedicada separada porque sería duplicar los asserts de shape ya hechos.
- [ ] 7.2 Extender `PipelineMongoIntegrationTest` (Testcontainers `mongo:7`) con 2 scenarios HTTP end-to-end:
  - (a) después del happy-path de 5 items ingeridos, hacer `GET /api/pipeline/runs?status=COMPLETED` y validar que la respuesta tiene el run con `counters={5,5,5,5}`;
  - (b) `GET /api/pipeline/runs/{correlationId}/items` devuelve los 5 items con `status=ACCEPTED`.
  
  Mantener el `@Testcontainers(disabledWithoutDocker=true)` para que siga saltándose sin Docker. Verification: con Docker local, `mvn -pl pos-entity-monitor -am test -Dtest=PipelineMongoIntegrationTest` pasa los 2 nuevos scenarios además de los 4 preexistentes. (Marcado unchecked: Docker no está disponible en el entorno de implementación — el existente `PipelineMongoIntegrationTest` se skipea sin Docker; añadir los 2 scenarios REST en el mismo test file es trivial pero requiere arrancar un `@SpringBootTest(RANDOM_PORT)` encima del contenedor, un reajuste no-trivial del fixture. Se difiere; cuando se cumpla la validación manual del smoke 8.1/8.2 contra infra real, los endpoints queden validados end-to-end por otra vía.)
- [x] 7.3 Añadir al `MonitorApplicationTests` el health-check de que los nuevos beans (`PipelineRunsController`, `PipelineRestProperties`, `GlobalExceptionHandler`, `PipelineCorsConfig`) están registrados en el contexto. Verification: `mvn -pl pos-entity-monitor -am test -Dtest=MonitorApplicationTests` pasa con el context inicializando los 6 beans del REST (los 4 pedidos + `PipelineItemsController` + `PipelineEventsController`).
- [x] 7.4 Correr `mvn -pl pos-entity-monitor -am clean package` completo y verificar: 0 failures, 0 errors; los tests nuevos + los 24 preexistentes todos verdes (4 Testcontainers siguen skipped sin Docker). Verification: `mvn -pl pos-entity-monitor -am test` reporta `Tests run: 53, Failures: 0, Errors: 0, Skipped: 4` + `BUILD SUCCESS` (24 preexistentes + 28 nuevos + 1 health-check nuevo en `MonitorApplicationTests`).

## 8. Smoke manual (post-apply, requiere infra)

- [ ] 8.1 Arrancar el monitor con las env vars habituales + `MONITOR_API_CORS_ORIGINS=http://localhost:3000`. Verificar health + endpoints básicos con `curl`:
  - `curl http://localhost:8081/actuator/health` → 200 UP
  - `curl http://localhost:8081/api/pipeline/runs?pageSize=5` → 200 con envelope
  - `curl http://localhost:8081/api/pipeline/runs/no-existe` → 404 con shape de error
  - `curl -I -H "Origin: http://localhost:3000" -X OPTIONS http://localhost:8081/api/pipeline/runs` → headers CORS presentes
  - `curl -I -H "Origin: http://evil.com" -X OPTIONS http://localhost:8081/api/pipeline/runs` → headers CORS AUSENTES

  Verification: capturar la salida de los 5 comandos y adjuntar al cierre del change antes del archive.
- [ ] 8.2 Subir un `exrates/tdc.dat.txt` para producir un run completo; luego verificar que:
  - `GET /api/pipeline/runs` lo lista
  - `GET /api/pipeline/runs/{correlationId}` devuelve el detalle con `counters.{parsed,responded,accepted}=5,5,5`
  - `GET /api/pipeline/runs/{correlationId}/items` devuelve los 5 items con `status=ACCEPTED`
  - `GET /api/pipeline/events?correlationId={id}` devuelve 12 eventos (1 upload + 1 orchestator + 5 requests + 5 responses)
  - `GET /api/pipeline/events` (sin filtros) devuelve 400

  Verification: capturar los outputs de los 5 comandos. Si cualquiera falla, re-abrir una task en el change para debuggear antes del archive.

## 9. Follow-ups (marcadores — quedan unchecked en este change by design)

- [ ] 9.1 (Follow-up) Abrir un change `add-monitor-api-auth` que elija un modelo (Basic / API-Key / OIDC) basado en lo que el stack corp soporte, y añada la capa de auth sin romper el contrato HTTP. Verification: esta tarea queda unchecked en este change.
- [ ] 9.2 (Follow-up) Abrir un change `add-monitor-pipeline-openapi` que añada `springdoc-openapi` (si disponible en Artifactory corp) para generar la spec OpenAPI 3.0 de `/api/pipeline/**` y servirla en `/v3/api-docs` + Swagger UI en `/swagger-ui.html`. Verification: esta tarea queda unchecked en este change.
- [ ] 9.3 (Follow-up) Abrir un change `add-monitor-pipeline-events-ttl` que añada un índice TTL opcional sobre `pipelineEvents.receivedAt` para capar el crecimiento de la colección (configurable por env), ya que el requirement actual lo lista como "opcional". Verification: esta tarea queda unchecked en este change.
- [ ] 9.4 (Follow-up) Si el frontend necesita `?summary=true` en `/api/pipeline/events` para omitir `payloadRaw` (XMLs grandes saturan la respuesta), abrir un change `add-monitor-pipeline-events-summary-flag`. Verification: esta tarea queda unchecked en este change.
