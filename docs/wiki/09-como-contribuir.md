# 9. Cómo contribuir

## Flujo de trabajo

1. Parte de `dev`: `git switch dev; git pull; git switch -c feat/<tema>`.
2. Si el cambio es grande o cambia un contrato, escribe primero una propuesta OpenSpec (ver abajo).
3. Haz commits pequeños, en inglés, con [Conventional Commits](https://www.conventionalcommits.org/).
4. Corre las pruebas del módulo que tocaste.
5. Abre el PR hacia **`dev`**. `main` no recibe PR directos.

### Mensajes de commit

```text
<tipo>(<alcance>): <descripción en imperativo>
```

| Tipo | Uso |
| :--- | :--- |
| `feat` | Funcionalidad nueva |
| `fix` | Corrección |
| `refactor` | Cambio interno sin cambio de comportamiento |
| `test` | Sólo pruebas |
| `docs` | Sólo documentación |
| `chore` | Build, dependencias, OpenSpec, etc. |

Alcances en uso: `monitor` (backend y UI de monitoreo), `ingest` (ingesta manual), `spec` / `openspec`, `modules`.

Ejemplos del historial: `feat(monitor): implement view for dlq`, `fix(monitor): skip duplicate rows`, `chore(spec): sync specs`.

### OpenSpec

Los cambios de diseño se documentan en `openspec/`:

- `openspec/specs/<capacidad>/spec.md`: cómo se comporta hoy cada parte (`entity-compiler`, `pos-entity-monitor`, `pos-entity-monitor-ui`, `monorepo-build`).
- `openspec/changes/<cambio>/`: propuesta en curso con `proposal.md`, `design.md`, `tasks.md` y los deltas de spec.
- `openspec/changes/archive/`: cambios terminados. Sirven para entender por qué se decidió algo.

En Cursor hay skills para esto: `openspec-propose`, `openspec-apply-change`, `openspec-archive-change`. Un cambio pequeño (corrección, ajuste visual) no necesita propuesta.

## Pruebas

```powershell
mvn clean package                                    # todo
mvn -pl liverflow-backend -am test
mvn -pl liverflow-backend -am test '-Dtest=!PipelineMongoIntegrationTest'
mvn -pl liverflow-backend -am test -Dtest=PipelineProjectionTest
mvn -pl entity-compiler -am test                     # necesita entity-compiler/.env

cd liverflow-ui
npm test
npm run type-check
npm run lint
```

No hay CI. **Antes del PR, corre al menos las pruebas y el `type-check` de lo que tocaste.**

Reglas para escribir pruebas:

- **Pruebas web:** levanta el servidor real (`@SpringBootTest(webEnvironment = RANDOM_PORT)`) y llama con `java.net.http.HttpClient`. `TestRestTemplate` y MockMvc no funcionan con el Artifactory corporativo.
- **Mongo real:** Testcontainers con `@Testcontainers(disabledWithoutDocker = true)`, para que la prueba se salte si no hay Docker. Registra la URI en `spring.mongodb.uri`.
- **Logs:** las pruebas de handlers usan `ListAppender<ILoggingEvent>` de Logback.
- **UI:** la lógica va en funciones puras de `utils/` o en helpers exportados, con su prueba en `__tests__/`.

## Arquitectura del backend

Antes de agregar una clase al backend, decide a qué feature y a qué capa pertenece ([liverflow-backend](04-liverflow-backend.md#arquitectura-hexagonal-por-feature)):

- **`core`:** Java puro. Ni Spring, ni Mongo, ni Jackson.
- **`application`:** orquesta; sólo framework de la lista blanca.
- **`infra`, `inbound`, `rest`, `ws`:** adaptadores; aquí sí va el framework.
- Un feature no importa otro feature; lo compartido va en `shared`.

Hoy las pruebas de frontera entre features no detectan violaciones (buscan el paquete viejo `org.poscompiler.monitor`). Revisa los imports a mano en el PR, o corrige las pruebas cambiando el patrón a `org\\.poscompiler\\.liverflow\\.`.

## Recetas

### Añadir una entidad al monitor

Ejemplo: una entidad `stores` que el orchestrator ya despacha.

1. **Handler** en `ingestion/inbound/orchestrator/StoresOrchestratorEventHandler.java`, copiando `ExratesOrchestratorEventHandler`:

   ```java
   @Component("storesOrchestratorEventHandler")
   public class StoresOrchestratorEventHandler implements PubSubMessageHandler {

       private static final String LISTENER = "orchestrator-stores";
       private static final PipelineStage STAGE = PipelineStage.ORCHESTRATOR;

       private final IngestEventUseCase ingestEventUseCase;

       public StoresOrchestratorEventHandler(IngestEventUseCase ingestEventUseCase) {
           this.ingestEventUseCase = ingestEventUseCase;
       }

       @Override
       public void handle(PubSubIncomingMessage message) {
           ingestEventUseCase.ingest(toIncomingMessage(message), LISTENER, STAGE);
       }

       private static IncomingMessage toIncomingMessage(PubSubIncomingMessage m) {
           return new IncomingMessage(m.messageId(), m.publishTime(), m.payload(), m.attributes());
       }
   }
   ```

2. **Configuración** en `application.yml`:

   ```yaml
   monitor:
     pubsub:
       listeners:
         orchestrator-stores:
           subscription-id: ${ORCHESTRATOR_STORES_SUBSCRIPTION_ID}
           handler: storesOrchestratorEventHandler
   ```

3. **Variable** `ORCHESTRATOR_STORES_SUBSCRIPTION_ID` en `liverflow-backend/.env.example`.
4. **Prueba de contexto:** agrega `"ORCHESTRATOR_STORES_SUBSCRIPTION_ID=test-..."` al `properties = {...}` de `LiverFlowApplicationTests`. Si no, falla con `Could not resolve placeholder`.
5. **Prueba del handler**, copiando la de exrates.
6. **Dominio:** agrega la entidad a `monitor.domains.servicios-retail.entities`.
7. **Infraestructura:** pide una suscripción **exclusiva del monitor** sobre el tópico de órdenes de esa entidad.

No hace falta nada más: el XML y la respuesta llegan por los listeners compartidos `worker-messaging-request` y `worker-messaging-response`, y la telemetría y la persistencia por los suyos. El framework de `shared/pubsub` no se toca.

Si la entidad trabaja con lotes como `prices`, revisa además las reglas de lotes en `PipelineProjection` y `utils/batchLanes.ts` en la UI.

### Añadir un listener de otro tipo

Si los datos son nuevos (una etapa que no existe):

1. Valor nuevo en `PipelineStage` (`shared/core/model`).
2. Rama nueva en el `switch` de `IngestEventService.ingest`. El `switch` es exhaustivo: si falta la rama, no compila.
3. Si hay que proyectar algo, un método en `PipelineProjection` que devuelva un `PipelineProjectionResult` nuevo, y su aplicación con los puertos de repositorio.
4. Handler, YAML, `.env.example` y `LiverFlowApplicationTests`, igual que en la receta anterior.
5. Si se guardan campos nuevos: documento Mongo (`shared/persistence/model`), mapper, DTO REST y tipos de la UI (`liverflow-ui/src/api/types.ts`).

### Añadir un endpoint REST

1. Método en el caso de uso de `query/core/port/in` y en su servicio de `query/application`.
2. Si necesitas una consulta nueva a Mongo, agrégala al puerto de `shared/core/port/out` y a su adaptador.
3. Endpoint en el controlador de `query/rest`, con DTO propio. **Nunca devuelvas el documento Mongo.**
4. Prueba con servidor real.
5. En la UI: endpoint en `api/apiSlice.ts` con sus `providesTags`, para que los avisos del WebSocket lo refresquen.

### Añadir un tema de WebSocket

1. Formato del mensaje en `realtime/ws` y método en `DomainEventPublisherPort` si lo dispara el dominio.
2. Envío en `PipelineChangeBroadcasterAdapter`; aceptar el tema en `PipelineWebSocketHandler`.
3. Emitir **después** de guardar en Mongo.
4. En la UI: suscribirse y manejar el tipo en `useRealtimeInvalidation.ts`.

### Añadir un endpoint externo a sondear

Sólo configuración: una entrada bajo `monitor.external-health.endpoints.<nombre>` con `url`, `interval-ms` y `timeout-ms` leídos de variables, y esas variables en `.env.example`. La UI lo muestra sola.

### Añadir una pantalla

1. Componente en `liverflow-ui/src/features/<área>/`.
2. Ruta en `src/app/routes.tsx`. Las rutas más específicas van antes (por ejemplo, `runs/:id/worker-events` antes de `runs/:id`).
3. Datos con hooks de RTK Query; errores con `useGlobalErrorToast`.
4. Estilos con los tokens del tema; nada de colores hex.

## Reglas que no hay que romper

- **Nunca uses la suscripción de un worker** ni compartas una entre dos listeners del monitor.
- **Nunca guardes en git** nombres reales de suscripciones, `.env`, credenciales ni datos de entrada (`examples/`, `output/`).
- **El monitor no escribe en sistemas ajenos.** Las únicas acciones hacia fuera son el `GET` de salud y el reenvío DLQ que pide un operador.
- **No uses la zona horaria de la JVM.** Trabaja con `Instant` en UTC. Si una fuente manda fechas sin zona, conéctala a `TimestampNormalizer` con su zona en `monitor.timestamps.zones.*`.
- **No simplifiques las reglas de negocio** de los mappers del compiler.
- **Los colores de la UI** van en `src/index.css`.

## Dependencias

El Artifactory corporativo no tiene todas las versiones. Antes de actualizar una dependencia, comprueba que se descarga.

| Dependencia | Versión fija | Motivo |
| :--- | :--- | :--- |
| `testcontainers-bom` | 1.19.3 | Las 1.20.x están incompletas en Artifactory. |
| JAXB | 4.0.0 | Más nuevas no disponibles. |
| opencsv | 5.7.1 | Más nuevas no disponibles. |
| `spring-cloud-gcp-dependencies` | 8.2.2 | Compatible con Boot 4.1. |
| `me.paulschwarz:springboot4-dotenv` | 5.1.0 | La variante `spring-dotenv` 4.x no funciona con Boot 4. |

`jackson-databind` está declarado explícitamente en el monitor porque Boot 4 ya no lo incluye con el starter web.

## Documentación

Si tu cambio altera el comportamiento, actualiza la página de la wiki que corresponda en el mismo PR. `AGENTS.md` es el contexto para asistentes de IA; manténlo coherente, pero la referencia para personas es esta wiki.
