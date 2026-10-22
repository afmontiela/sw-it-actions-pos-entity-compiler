# Design

## Context

Ver `proposal.md` para motivación. Resumen del estado actual relevante a este diseño:

- **Backend** (`pos-entity-monitor`): Spring Boot 4.1 + Java 21 en puerto `8081`. Los 4 handlers Pub/Sub (`events/filestorage`, `events/orchestrator`, `events/worker/messaging/{Request,Response}`) convergen todos en:
  ```
  log.info(...) → PipelineEventWriter.append(message, listener, stage)
                → PipelineRunService.apply(event)
  ```
  `PipelineRunService.apply` hace `switch(event.getStage())` y despacha a `applyGcsUpload` / `applyOrchestrator` / `applyParserOutput` / `applyMessagingResponse`. Cada rama hace 1-4 `mongoTemplate.upsert(...)` / `updateFirst(...)` sobre `pipelineRuns` o `pipelineItems`. Si **cualquier** operación lanza, la excepción burbujea al handler Pub/Sub → NACK → reentrega (dedupe en `PipelineEventWriter` colapsa la 2ª vuelta).
- **REST**: 6 endpoints `GET /api/pipeline/**`, con `GlobalExceptionHandler` scoped a `basePackages = "org.poscompiler.monitor.rest"` (NO lo tocamos — scope quirúrgico, protege `/actuator/**`). CORS registrado solo para `/api/pipeline/**` cuando `MONITOR_API_CORS_ORIGINS` tiene al menos un origen; vacío = sin headers CORS.
- **Mongo**: 3 colecciones (`pipelineEvents`, `pipelineRuns`, `pipelineItems`), writes idempotentes vía `(listener, messageId)` + `$setOnInsert`/`$inc`/`$addToSet`. Un cambio REAL en estado = exactamente una tupla `(upsert/update exitoso en Mongo)` por evento Pub/Sub recibido una sola vez.
- **Frontend** (`pos-entity-monitor-ui`): Vite 5 + React 18 + RTK Query 2. Polling en `RunsDashboard` (lista) y `RunDetail` (detalle), vía `pollingOptions()` que lee `VITE_POLLING_INTERVAL_MS` (default 5000ms, 0 desactiva). `setupListeners(store.dispatch)` ya cableado para `refetchOnFocus`/`refetchOnReconnect`. Toasts globales por error vía `useGlobalErrorToast`.
- **Deployment**: 1 sola instancia del monitor (jar), detrás de un reverse-proxy / LB. CORS en dev viene en `http://localhost:5173 ↔ http://localhost:8081` como preflight real. UI en prod servida como estáticos; backend separado.

**Lo que NO existe**: ni la mínima línea de WebSocket / SSE / STOMP en todo el repo (verificado con `rg -i`). Es greenfield en ambos lados.

## Goals / Non-Goals

**Goals:**
- Entregar actualizaciones en vivo con latencia **< 500ms** desde la escritura exitosa a Mongo hasta el refetch disparado en la UI (en ventana normal; con un rtt razonable).
- Mantener el REST **intacto** — ni un solo campo nuevo en los DTOs existentes ni cambio de shape. El WS es un canal adicional, no un reemplazo del REST (el REST sigue siendo la fuente de verdad del shape).
- **Zero cambio de UX degradada** cuando el WS falla: el fallback a polling es automático y transparente; el operador que vino de la versión anterior no nota diferencia salvo que ahora puede ver cambios al instante.
- Costo cero cuando el feature está apagado (`MONITOR_WS_ENABLED=false` o UI buildeada sin el flag): ni suscripción al bus de eventos, ni holding de sesiones, ni serialización extra.
- Preservar la convención del AGENTS.md: feature flags por env var, DTOs separados de los `@Document`, logs claros al arranque, tests que corren sin daemon de Docker.

**Non-Goals:**
- **No** se añade push al `ItemDetail`, `EventsExplorer` ni `EventDetail`. Scope deliberadamente igual al polling actual (decisión del usuario — opción `parity`). Añadirlos es trivial después (mismo mapeo de tags), pero mantener el scope pequeño reduce la superficie del change.
- **No** se implementa un bus externalizado (Redis / Pub/Sub) para fan-out multi-instancia. Hoy el monitor corre como instancia única; se documenta como "future work" si en el futuro se activa autoscaling.
- **No** se añade autenticación al WebSocket. El REST hoy es abierto (perímetro de infra), así que exigir auth solo al WS crearía inconsistencia y bloqueo falso. Follow-up explícito, no en este scope (igual que `add-monitor-api-auth` quedó unchecked al añadir el REST).
- **No** STOMP, **no** SockJS, **no** `socket.io`. Spec explícito del usuario (opción `raw_ws`) + principio de mínima dependencia.
- **No** push de payloads completos (opción `invalidate_only`). Solo señales de invalidación; el REST sigue siendo fuente de verdad del shape.
- **No** se cambia el `GlobalExceptionHandler` ni el `PipelineCorsConfig` — se complementan en paralelo, no se tocan.

## Decisions

### D1 — WebSocket raw sobre STOMP/SockJS/socket.io

**Decisión**: `spring-boot-starter-websocket` + extender `TextWebSocketHandler`. Cliente: `WebSocket` nativo del browser. Protocolo propio minúsculo con 2 verbos (`subscribe` / `unsubscribe`) y 3 tipos de evento (`run.created`, `run.updated`, `item.updated`).

**Rationale**:
- STOMP añade broker + autoconfig + stompjs en el frontend (~50KB gzipped). Overkill para 3 topics y 0 features de pub/sub que STOMP ofrece (ACKs, headers, destinos variables, transacciones).
- SockJS existía para suplir browsers sin WebSocket (IE9). En 2026 todos los navegadores modernos tienen WebSocket nativo. Baggage puro.
- `socket.io` es otro protocolo propio con libs cliente + servidor específicos. Spring no lo soporta sin adapters; sería traer `netty-socketio` o similar, otra dependencia pesada. No vale.
- Raw WebSocket: 1 clase en backend (`TextWebSocketHandler`), 1 config bean, 0 libs en frontend. El protocolo propio son 3 strings constantes.

**Alternativas consideradas**:
- **SSE (Server-Sent Events)**: unidireccional (lo único que necesitamos), auto-reconnect nativo del browser, atraviesa proxies HTTP sin configuración extra, cero library en el frontend. Técnicamente **superior** para este caso de uso, pero el usuario pidió explícitamente WebSocket. Se descartó para honrar el pedido.
- **GraphQL Subscriptions**: desproporcionado — sería traer un servidor GraphQL completo solo para 3 topics. Descartado.
- **Long polling (manual)**: equivalente a polling con mejor latencia pero más complejo que WS. Sin ventaja.

### D2 — Payload de eventos: solo identificadores + timestamp (invalidation-only)

**Decisión**: El servidor emite frames como:
```json
{"type":"run.updated","correlationId":"34f50155-...","updatedAt":"2026-10-15T14:52:00Z"}
{"type":"item.updated","fileName":"exchangeRate-abc.xml","correlationId":"34f...","updatedAt":"..."}
{"type":"run.created","correlationId":"<new-cid>","updatedAt":"..."}
```
El cliente invalida tags RTK Query (`{type:"Run", id:correlationId}`, `{type:"RunItems", id:correlationId}`, `{type:"Item", id:fileName}`, `{type:"Run", id:"LIST"}`) y RTK Query dispara el refetch automáticamente **solo si hay hooks montados que escuchan esa tag** (default de RTK Query — gratis).

**Rationale**:
- **REST sigue siendo única fuente de verdad del shape**. Si mañana se agrega un campo al `PipelineRunResponse`, cambia en 1 lugar (`PipelineRunMapper`) y la UI lo ve automáticamente al próximo refetch. No hay que mantener 2 serializadores sincronizados.
- **Idempotencia barata**: una reentrega del mismo evento genera una invalidación duplicada, que a lo sumo dispara 1 refetch extra (RTK Query dedupe internamente mientras hay un fetch in-flight). Sin efectos de doble-escritura ni divergencia de estado.
- **Fan-out barato en el servidor**: enviar 100 bytes/evento vs varios KB del DTO completo. En un run con 100 items, el broadcast total es ~10KB vs. ~500KB. Diferencia significativa si N clientes están conectados.
- **Scope de scaling más amplio**: el bus in-process solo envía señales; migrar a Redis Pub/Sub mañana es mover `~5 líneas` (publicar el mismo JSON a un channel Redis en vez de iterar sesiones locales).

**Alternativas consideradas**:
- **Push full payload** (opción `full_payload`): elimina 1 round-trip REST pero duplica serialización en el backend (hay que mapear al DTO para el REST **y** para el WS) y hace que agregar un campo al modelo requiera cambios coordinados. Sin ganancia proporcional al costo.
- **Híbrido** (push deltas para listados, refetch REST para detalles): más complejo (hay que decidir qué es "delta pequeña" y qué no), para una ganancia marginal.

### D3 — Broadcast se dispara al final de cada rama de `PipelineRunService.apply`, no en el handler Pub/Sub

**Decisión**: Inyectar `PipelineChangeBroadcaster` en `PipelineRunService` y llamar al final de cada `applyXxx`, inmediatamente después del `mongoTemplate.upsert/updateFirst` exitoso. No llamarlo desde los `*EventHandler.handle(...)`.

**Rationale**:
- **Garantía de "write-then-notify"**: si Mongo falla y lanza, la línea del broadcast no se ejecuta → zero eventos espurios enviados a clientes que después no verían la data al refetchear.
- **Punto único de evolución**: cuando se añada una nueva stage al `PipelineStage` enum (que es el patrón ya establecido), extender el `switch` del `apply` incluye el `broadcaster.xxx(...)` sin tocar el handler ni el framework Pub/Sub.
- Mantiene la asimetría del log: `log.info` sigue viviendo en el handler (semánticamente "mensaje recibido"), el broadcast vive en el service (semánticamente "estado cambiado").

**Alternativas consideradas**:
- **Broadcast en el handler Pub/Sub, después de `runService.apply`**: funciona porque si `apply` lanzó, no se llega al broadcast. Rechazado porque obliga a los 4 handlers a conocer al broadcaster explícitamente (hoy no lo conocen) — y añadir una stage nueva requeriría editar su handler.
- **Mongo Change Streams**: en vez de que el servicio notifique, un listener de change streams observa `pipelineRuns`/`pipelineItems` y emite. Más desacoplado pero (a) requiere réplica set o `--replSet` en el Mongo local, (b) añade latencia (el oplog tail NO es instantáneo — 10-100ms típico), (c) complica tests. Sobrespecificación para 1 instancia escribiendo.

### D4 — Fallback a polling con ventana de gracia para evitar flapping

**Decisión**: Variable global `wsConnected: boolean` en un `realtimeSlice` de Redux. Cuando el socket se cae, se arranca un timer de `VITE_REALTIME_FALLBACK_THRESHOLD_MS` (default 10s). Si el socket se re-abre dentro de la ventana, cancelar el timer sin tocar nada. Si expira, setear `wsConnected = false` → los componentes que usan `pollingOptions()` leen este estado via selector y recomputan `pollingInterval`.

**Rationale**:
- **Transiciones de red son normales**: suspender el laptop, cambiar de WiFi a 4G, reverse-proxy que recicla conexiones cada 60s. Si cada disconnect activara polling por 5s y después lo apagara, el operador vería el indicador parpadeando sin razón, y RTK Query dispararía 1 refetch al activarse polling.
- **10s es suficiente para cubrir ~95% de blips reales** sin ser una ventana molesta en caso de outage real (el usuario espera 10s y ya tiene polling como fallback — comportamiento anterior).

**Alternativas consideradas**:
- **Transición inmediata** sin ventana de gracia: más simple pero causa el flapping descrito arriba.
- **Transición después de N reconexiones fallidas** (p.ej. 3): más adaptativo pero el usuario pierde la noción de cuánto tiempo lleva sin tiempo real. Peor en incidentes largos.

### D5 — Protocolo subscribe/unsubscribe en el payload JSON vs. ruta WS

**Decisión**: Un solo endpoint `/ws/pipeline` + el cliente envía frames JSON `{"type":"subscribe","topic":"runs"}` para "activar" un flujo. Default: cliente conectado NO recibe nada hasta hacer `subscribe`.

**Rationale**:
- **1 socket, N flujos**: la UI mantiene 1 conexión y puede entrar/salir de topics según en qué ruta esté sin cerrar/abrir sockets. Economía de recursos del servidor (1 socket por tab) + simplicidad (1 handler, 1 config CORS, 1 validación de origin).
- **Default silencioso**: si un cliente abre el socket pero no se suscribe (bug en el frontend, versión vieja), no consume ancho de banda ni memoria. El operador no ve "fantasmas" en los logs.

**Alternativas consideradas**:
- **Múltiples rutas** (`/ws/runs`, `/ws/items`): más URL design "a la REST" pero multiplica conexiones y configs; sin ventaja. Rechazado.
- **Broadcast a todos** (sin subscribe): más simple de implementar pero rompe el principio de "zero work si nadie mira" — un cliente en `/events/<id>` recibiría push de `item.updated` que no le sirven. Rechazado.

### D6 — Reutilizar `MONITOR_API_CORS_ORIGINS` para validar `Origin` del handshake WS

**Decisión**: El handshake WS valida el header `Origin` entrante contra la misma lista que `PipelineCorsConfig` usa. Sin la env var o con lista vacía → acepta cualquier origin (consistente con el default permisivo del REST).

**Rationale**:
- **1 lista, 2 canales**: operador configura `MONITOR_API_CORS_ORIGINS=https://ui.example.com` una sola vez; cubre REST y WS. Menos chance de error de configuración (olvidarse de duplicar la env en dos vars distintas).
- **Semántica correcta**: CORS es sobre "qué origen tiene permiso de usar la API de este server". WS no tiene preflight pero el `Origin` del handshake es exactamente el mismo concepto. Reutilizar la lista es la decisión correcta, no un hack.

**Alternativas consideradas**:
- **Nueva env var `MONITOR_WS_ALLOWED_ORIGINS`**: duplicación innecesaria, risk de divergencia de config. Rechazado.
- **Sin validación de Origin**: aceptable mientras el REST también sea abierto, pero deja el WS más abierto que el REST en el momento que se habilite CORS. Mejor cerrarlo igual.

### D7 — `MONITOR_WS_ENABLED` como feature flag

**Decisión**: Env var booleana leída al arranque. `false` ⇒ el `@Bean WebSocketConfigurer` no se registra (ni endpoint ni handler) y el `PipelineChangeBroadcaster` es un no-op (los métodos `runUpdated` / `itemUpdated` retornan inmediatamente). `true` (default) ⇒ todo activo.

**Rationale**:
- **Kill switch de infraestructura**: si el WS causa problemas en prod (consumo de FDs, bug de reconexión, lo que sea), el operador apaga sin recompilar y la UI cae al polling automáticamente.
- **Costo cero cuando apagado**: el no-op del broadcaster evita cualquier allocation (Set vacío, 0 iteraciones).

**Alternativas consideradas**:
- **No feature flag**: más simple pero sin escape hatch. Rechazado para prod safety.

### D8 — Un solo WebSocket global en la UI (singleton), no uno por componente

**Decisión**: `src/api/realtime.ts` expone un objeto singleton con la conexión. `useRealtimeInvalidation()` se monta UNA SOLA VEZ en `AppShell` (o `App.tsx`), suscribe a ambos topics al conectar, y dispatcha invalidaciones. Los componentes individuales NO abren sockets ni se suscriben directamente.

**Rationale**:
- **1 socket por tab**: el browser abre 1 solo WS compartido por todas las rutas; navegar entre páginas no cierra/abre nada.
- **Un solo punto de reconexión**: el singleton maneja backoff; los componentes montan/desmontan sin preocuparse del transporte.
- **Testing**: el singleton es mockeable al 100% (vitest `vi.mock`); los componentes son indiferentes al transporte.

**Alternativas consideradas**:
- **Hook `useRealtime` por componente**: cada componente crea su propio handler. Multiplicaría la lógica de reconexión, confundiría el conteo de sockets abiertos en DevTools. Rechazado.

### D9 — Dedupe de reconexión por visibilidad de pestaña

**Decisión**: Cerrar el socket con código 1000 cuando `document.visibilityState === "hidden"` por más de 60s; re-abrirlo (y re-enviar los `subscribe`s) cuando vuelve a `visible`.

**Rationale**:
- Pestañas en background que acumulan sockets abiertos son el patrón #1 de dolor en apps SPA de monitoreo. 1 operador que deja 10 tabs del dashboard en background = 10 sockets vivos consumiendo recursos en el server por nada (visibilidad oculta ⇒ no se renderiza nada; el usuario no ve updates aunque le lleguen).
- Mismo principio que `skipPollingIfUnfocused: true` que ya aplica RTK Query para el polling.
- 60s es una ventana suficiente para cambios rápidos de tab (Alt+Tab, cambiar workspace); evita cerrar/abrir si el usuario alterna.

**Alternativas**:
- **Nunca cerrar**: más simple, peor para el servidor. Rechazado.
- **Cerrar inmediatamente al `hidden`**: puede causar flapping si el usuario alterna tabs rápido. 60s es el compromiso razonable.

## Risks / Trade-offs

- **[R1] Fan-out roto en multi-instancia** → Hoy el monitor corre como 1 instancia (verificable: no hay `replicas` ni `autoscaling` en ningún yaml del repo, y el AGENTS no menciona scaling). Si en el futuro se activa autoscaling, un operador conectado al pod A no vería eventos escritos por el pod B. **Mitigación**: documentar explícitamente en el AGENTS.md ("limitación conocida: WS requiere sticky sessions o bus externo si se escala horizontalmente"); el fix natural es un `MessageBroker` interface con 2 impls (`InProcessMessageBroker`, `RedisMessageBroker`) elegidos por env, pero NO es parte de este scope. La migración futura solo toca el bind del `PipelineChangeBroadcaster` — ni el REST ni la UI cambian.

- **[R2] Reverse-proxy no soporta `Upgrade: websocket`** → Nginx y GCP LB sí, pero una config descuidada puede quitar el header `Connection: upgrade` al reenviar. **Mitigación**: documentar en el README del backend el requisito; el fallback a polling cubre el caso "WS bloqueado por infra" automáticamente — el operador ve el chip "polling" en el topbar y abre un ticket; la UI sigue funcionando.

- **[R3] Flood de eventos si un run tiene 10,000 items y todos cambian en pocos segundos** → Cada `item.updated` genera 1 frame WS al broadcaster, que lo envía a N clientes. 10K eventos × N clientes = 10K×N frames. **Mitigación**: la mayoría se absorbe gracias a (a) solo clientes suscritos al topic `items` reciben, (b) RTK Query dedupe refetches concurrentes del mismo `getRunItemsQuery`. Si en operación real resulta ser un problema, se añade coalesce / debounce en el broadcaster (p.ej. "no emitir más de 10 `item.updated` por segundo para el mismo `correlationId`"), pero NO se pre-optimiza aquí — los números reales son `<1000 items/run` según los specs.

- **[R4] Clientes maliciosos pueden conectar y mantener sesiones abiertas** → El WS es abierto (sin auth, igual que el REST). Un adversario con `curl --upgrade` puede abrir N sockets. **Mitigación**: la validación de `Origin` cubre browsers (que respetan `Origin`); clientes nativos pueden pasarlo pero el riesgo es equivalente al del REST abierto. Si en el futuro se añade auth al REST (follow-up explícito), el mismo mecanismo se extiende al handshake WS leyendo el token del header o un query param en la URL.

- **[R5] Backoff indefinido drena batería en móvil** → Un operador que deja la UI abierta con el backend caído sigue reintentando cada 30s para siempre. **Mitigación**: el cap de 30s es suficientemente conservador; además el close-on-hidden (D9) corta cuando la pestaña queda oculta. Si en el futuro se requiere corte duro tras N minutos, se añade un `maxRetries` que al expirar deja el estado "polling only" y requiere interacción del usuario para reintentar.

- **[R6] Prettier/eslint pueden tener objeciones** → Convención del repo: no hay fail de CI por linter (el único checkpoint es buildear). El código del WS cliente se escribirá siguiendo las mismas convenciones de los helpers existentes (`src/api/polling.ts`, `src/api/apiSlice.ts`). Mitigación: nada específico — basta correr `npm run lint` antes de PR y arreglar los findings mecánicamente.

- **[R7] Testcontainers ya trae 3 min de pop-up de Docker** → Los tests nuevos del backend NO deben requerir Testcontainers; los specs funcionales del WebSocket (handshake, subscribe, broadcast) se cubren con Mockito puro sobre `PipelineChangeBroadcaster` y, para el extremo-a-extremo, un server embebido con `RANDOM_PORT` + cliente JDK `HttpClient.newWebSocketBuilder()` (JDK 21 trae WS client nativo — cero dependencias de test extra). Mongo se mockea igual que `PipelineRunServiceTest` ya hace.

## Migration Plan

Deploy:
1. **Backend first**: subir el nuevo jar con `MONITOR_WS_ENABLED=true` (default) y `MONITOR_API_CORS_ORIGINS` ya poblado para el UI prod (ya está, es prerequisito del REST). El endpoint `/ws/pipeline` queda activo pero sin clientes.
2. **UI después**: build + deploy del nuevo `dist/`. En el primer render se conecta al WS; si falla, cae a polling (comportamiento viejo). Zero downtime.
3. **Verificar**: con DevTools `Network → WS` abierto en el browser, confirmar que la conexión se establece y los frames entrantes aparecen al hacer un upload de prueba.

Rollback:
- **Backend only**: setear `MONITOR_WS_ENABLED=false` y reiniciar. La UI cae automáticamente a polling tras `VITE_REALTIME_FALLBACK_THRESHOLD_MS` (10s). Zero downtime.
- **UI only**: redeployar el `dist/` anterior. El browser conecta al polling de siempre, el WS backend sigue activo sin clientes (overhead despreciable).
- **Full rollback**: deploy del jar anterior sin `spring-boot-starter-websocket` (si el fallback no fuera suficiente por alguna razón imprevista). El REST queda idéntico.

## Open Questions

Ninguna que afecte specs, approach o tasks. Las decisiones de este diseño son suficientes para proceder a implementación.
