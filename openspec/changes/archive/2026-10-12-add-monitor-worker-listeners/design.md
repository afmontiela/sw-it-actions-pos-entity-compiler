# Design

## Context

La fase 1 del monitor (ya archivada) construyó un framework reutilizable en `org.poscompiler.monitor.pubsub.*` (`PubSubMessageHandler`, `PubSubIncomingMessage`, `PubSubListenersProperties`, `PubSubListenerRegistrar`, `PubSubAutoConfiguration`) y lo ejercitó con un único handler concreto, `GcsUploadEventHandler`, bajo `events/filestorage/`. El registro de listeners vive en `application.yml` bajo `monitor.pubsub.listeners.*`, con `subscription-id` leído desde una variable de entorno y `handler` como nombre de bean Spring.

Esta fase extiende esa fundación con dos nuevos listeners concretos: `worker-parser-exrates` (primer piloto de los parsers por entidad) y `worker-messaging` (único listener para las notificaciones del worker que envía mensajes salientes). Ver `proposal.md` para la motivación.

Framework, dependencias (`spring-cloud-gcp-starter-pubsub:8.2.2`), BOM del parent-pom, `PubSubListenerRegistrar`, contrato ACK/NACK y arranque Spring Boot ya existen y NO se tocan en esta fase.

## Goals / Non-Goals

**Goals:**
- Demostrar que el framework de fase 1 soporta nuevos listeners **sin modificar una sola línea** de `pubsub/*` — todo el change nuevo vive en `events/worker/*`, `application.yml`, `.env.example` y tests.
- Introducir un package layout escalable (`events/worker/{parser,messaging}/*`) listo para absorber los parsers de las entidades restantes (prices, stores, letters, etc.) en fases posteriores sin reorganizar nada.
- Mantener fail-fast estricto: si las dos nuevas env vars faltan, el monitor NO arranca (igual trato que las 3 vars de fase 1).
- Mantener el patrón "placeholders-only" en `application.yml`: ningún nombre de suscripción productiva se comitea.

**Non-Goals:**
- Parsear el payload de los mensajes a POJOs tipados por entidad. Esta fase es log-only.
- Persistir eventos, correlacionarlos con registros del compiler, o exponerlos por REST.
- Añadir dependencias nuevas, cambiar la versión del starter o del BOM, o tocar el pom raíz.
- Modificar el framework reutilizable (`pubsub/*`). Si algo del framework no soporta un caso nuevo, es señal de reabrir fase 1, no de hacerlo aquí.
- Procesar los demás parsers (prices, stores, commercialhierarchy, letters, users). Sólo `exrates` como piloto.
- Discriminar los tipos de evento del worker-messaging (sent/failed/retried) a nivel de suscripción. Esa discriminación, si llega a necesitarse, vive en los atributos del mensaje y la hace el handler futuro — en esta fase el handler sólo loguea.

## Decisions

### D1 — worker-parser: una suscripción por entidad (vs una compartida)

Cada entidad del worker-parser recibe su propia suscripción con su propio handler-bean y su propia env var `*_SUBSCRIPTION_ID`. Esta fase arranca únicamente con `worker-parser-exrates`; las entidades siguientes replican el mismo molde (`worker-parser-prices`, `worker-parser-stores`, etc.).

**Alternativa descartada**: UNA suscripción compartida `worker-parser` con un dispatcher interno que rutea por `attributes.entityType`. Más código de routing + acoplamiento operacional (si un parser rompe, afecta a todos; no se pueden escalar/pausar independientemente; dead-letter policy compartida).

**Rationale**: aislamiento operacional, escalado independiente, y mapping 1:1 directo entre `handler-bean ↔ sub ↔ env var` que ya se validó con `gcs-upload`.

### D2 — Package layout `events/worker/{parser,messaging}/*`

Organizado por "origen del evento". `events/filestorage/` queda intacto para GCS; los nuevos handlers viven bajo `events/worker/parser/ExratesParserEventHandler` y `events/worker/messaging/WorkerMessagingEventHandler`. Fases futuras del worker-parser añaden peers en `events/worker/parser/` (uno por entidad); otros workers o fuentes de eventos añadirían hermanas en `events/<nueva-fuente>/`.

**Alternativas descartadas**:
- Plano bajo `events/` (`events/workerparser/`, `events/workermessaging/`): menos agrupación semántica, difícil de escalar cuando `events/worker/parser/` tenga 5+ handlers.
- Por entidad primero (`events/exrates/ParserEventHandler`, `events/prices/ParserEventHandler`): rompe la agrupación por origen, dificulta compartir utilidades entre parsers.

### D3 — worker-messaging: un listener único (vs 3 por tipo de evento)

El worker publica a UN tópico que emite notificaciones agnósticas de resultado; si hay discriminación (sent/failed/retried), vive en los atributos del mensaje. Un solo listener suscribe, un solo handler loguea.

**Alternativa descartada**: 3 suscripciones separadas (`worker-messaging-sent`, `worker-messaging-failed`, `worker-messaging-retried`) con 3 handlers. Requiere que el worker publique a 3 tópicos o que la infra cree 3 suscripciones filtradas sobre el mismo tópico, lo cual complica el ownership de infra sin beneficio claro mientras los handlers sean log-only.

### D4 — Extender la capability `pos-entity-monitor` (vs crear capabilities nuevas)

Delta spec añade requirements al mismo capability path (`openspec/specs/pos-entity-monitor/spec.md`). No se crea `worker-parser-events` ni `worker-messaging-events` como capabilities separadas.

**Rationale**: mismo módulo, mismo framework, mismo contrato ACK/NACK, mismo arranque. Dividir en N capabilities fragmenta la spec sin reflejar fronteras reales de dominio o módulo.

### D5 — Log-only en esta fase (vs log + parse, o full pipeline)

Los dos nuevos handlers hacen exactamente lo mismo que `GcsUploadEventHandler`: logline INFO con `messageId`, `publishTime`, `attributes`, `payloadAsUtf8()`. Nada más.

**Rationale**: cerrar cañerías primero (validar que suscripción + credenciales + binding al tópico está correcto end-to-end), parsear en fases posteriores cuando el schema del payload de cada worker esté estabilizado y haya consumidores downstream.

### D6 — Convención de naming para env vars y bean names

- **Env vars**: `WORKER_<CATEGORY>_[<SPECIFIER>_]SUBSCRIPTION_ID` → `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_SUBSCRIPTION_ID`. El `<SPECIFIER>` es opcional (`worker-messaging` no tiene sub-tipo, `worker-parser` sí porque hay uno por entidad).
- **Listener names** (clave en `application.yml`): `worker-parser-<entity>`, `worker-messaging`.
- **Bean names** (y clases): `<entity>ParserEventHandler` (p.ej. `ExratesParserEventHandler`, bean `exratesParserEventHandler`), `WorkerMessagingEventHandler` (bean `workerMessagingEventHandler`).

Documentado para que al añadir los demás parsers (prices, stores, ...) el nombre se derive mecánicamente.

### D7 — Framework `pubsub/*` queda INTACTO

Cero cambios en `PubSubMessageHandler`, `PubSubIncomingMessage`, `PubSubListenersProperties`, `PubSubListenerRegistrar`, `PubSubAutoConfiguration`. Esto es parte del contrato: el framework declara que registrar un nuevo listener NO requiere tocar su código (ver requirement "Abstracción genérica de listener de Pub/Sub" del main spec). Esta fase es la primera prueba empírica de ese contrato con handlers que no vienen de infraestructura (GCS) sino de workers de dominio.

## Risks / Trade-offs

- [Añadir una nueva env var por cada parser futuro duplica la cuenta rápidamente — con 5 entidades el monitor requerirá 8 env vars] → **Mitigación**: pattern consistente documentado en `AGENTS.md` + `.env.example`; en un entorno real cada ambiente ya setea 3 vars (de fase 1), añadir 2–6 más por fase sigue siendo manejable con cualquier gestor de secretos (direnv, 1Password, GCP Secret Manager, variables de GCE/GKE).
- [Logs potencialmente ruidosos si los workers publican con alta frecuencia] → **Mitigación**: nivel INFO (bajable a DEBUG por categoría de log en `application.yml`); fases posteriores reemplazarán el log por lógica útil, momento en el que el ruido deja de serlo.
- [Nombre de suscripción productivo cambia por entorno (dev/staging/prod)] → **Mitigación**: ya resuelto por el patrón de env vars; cada entorno setea su propio nombre. `application.yml` sólo lleva placeholders.
- [Si una de las 2 suscripciones no está creada en GCP, el monitor arranca "sano" según `awaitRunning` pero falla luego con `NotFoundException` al primer poll] → **Mitigación**: documentar en `AGENTS.md` el mismo gotcha ya aprendido en fase 1 (el error aparece DESPUÉS del "Started listener" log); operacionalmente, infra verifica binding al tópico antes de dar green-light al despliegue.
- [MonitorApplicationTests se vuelve más frágil si cada fase añade más env vars al `properties = {...}`] → **Mitigación**: las vars de arranque son parte del contrato observable; es correcto que el test las refleje. Alternativa futura: un helper `@TestPropertySource` compartido si crece a >8 vars.

## Migration Plan

1. **Pre-despliegue (infra)**: crear las dos nuevas suscripciones productivas (`worker-parser-exrates` y `worker-messaging`) en GCP con binding al tópico publicado por el worker correspondiente, y otorgar `roles/pubsub.subscriber` al service-account del `GOOGLE_APPLICATION_CREDENTIALS` del monitor.
2. **Despliegue**: setear las dos nuevas env vars en el entorno destino y desplegar la nueva versión del JAR. Si cualquiera de las 5 vars falta, el monitor NO arranca (fail-fast).
3. **Verificación**: `GET /actuator/health` → 200 UP; logs incluyen 3 líneas `Started listener name=... subscriptionId=...` (una por listener); publicar un mensaje de prueba a cada tópico y verificar la línea INFO en los logs.
4. **Rollback**: redesplegar la versión anterior del JAR. No hay cambios de framework, dependencias o infraestructura compartida; sólo quedan las dos suscripciones nuevas en GCP sin consumidor, lo cual es inocuo (se van llenando y expiran según `message retention duration` configurado en GCP).

## Open Questions

Ninguna que bloquee specs, approach o breakdown de tareas. Los nombres literales de las suscripciones productivas en cada entorno los decide infra y se inyectan por env var — su valor no afecta ninguno de los artefactos de este change.
