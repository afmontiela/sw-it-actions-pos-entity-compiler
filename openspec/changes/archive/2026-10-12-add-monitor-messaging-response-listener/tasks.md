# Tasks

## 1. Preflight (zero changes to framework, deps, other handlers)

- [x] 1.1 Confirm no edits are needed in `pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/*` (D6 of design). Verification: `git diff pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/` at end of change is empty.
- [x] 1.2 Confirm no edits are needed in the 3 existing handlers (`events/filestorage/GcsUploadEventHandler`, `events/worker/parser/ExratesParserEventHandler`, `events/worker/messaging/WorkerMessagingEventHandler`). Verification: `git diff` for those 3 files at end of change is empty.
- [x] 1.3 Confirm `pom.xml` (root) and `pos-entity-monitor/pom.xml` need no edits. Verification: `git diff pom.xml pos-entity-monitor/pom.xml` is empty at end of change.

## 2. New handler class

- [x] 2.1 Create `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingResponseEventHandler.java`: `@Component("workerMessagingResponseEventHandler") class WorkerMessagingResponseEventHandler implements PubSubMessageHandler` whose `handle(PubSubIncomingMessage msg)` logs at INFO `worker-messaging-response event: messageId={} publishTime={} attributes={} payloadUtf8={}`. Verification: `mvn -pl pos-entity-monitor -am compile` succeeds and the class file lands at `pos-entity-monitor/target/classes/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingResponseEventHandler.class`.

## 3. Declarative registration in `application.yml`

- [x] 3.1 Add one entry under `monitor.pubsub.listeners.*` in `pos-entity-monitor/src/main/resources/application.yml`: `worker-messaging-response: {subscription-id: ${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}, handler: workerMessagingResponseEventHandler}` right after the existing `worker-messaging` entry. Verification: `grep -E 'worker-messaging-response|WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID|workerMessagingResponseEventHandler' pos-entity-monitor/src/main/resources/application.yml` prints the key, env var placeholder and handler bean name; the yml still contains no literal productive subscription name.

## 4. `.env.example` documentation

- [x] 4.1 Add `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=<nombre-de-tu-sub-de-respuesta-messaging>` to `pos-entity-monitor/.env.example` with an inline comment explaining that this is the subscription (not the topic) that consumes responses from the API that worker-messaging calls, mirroring the format used by the other 5 vars. Verification: `cat pos-entity-monitor/.env.example` shows 6 vars (5 existing + 1 new), each with a one-line comment; no real subscription names are committed.

## 5. Patch `MonitorApplicationTests`

- [x] 5.1 Update `pos-entity-monitor/src/test/java/org/poscompiler/monitor/MonitorApplicationTests.java` so its `@SpringBootTest(properties = {...})` passes synthetic value for `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=test-worker-messaging-response` in addition to the existing 4 placeholders (`GCP_PROJECT_ID`, `GCS_UPLOAD_SUBSCRIPTION_ID`, `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID`, `WORKER_MESSAGING_SUBSCRIPTION_ID`). Also update the Javadoc that lists the placeholders. Verification: `mvn -pl pos-entity-monitor -am test -Dtest=MonitorApplicationTests` passes; the captured startup log shows 4 `Started listener name=...` lines (gcs-upload, worker-parser-exrates, worker-messaging, worker-messaging-response).

## 6. Unit test for the new handler

- [x] 6.1 Add `pos-entity-monitor/src/test/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingResponseEventHandlerTest.java` modeled after `WorkerMessagingEventHandlerTest`: attach a Logback `ListAppender<ILoggingEvent>` to the handler's logger, invoke `handle(...)` with a `PubSubIncomingMessage` carrying known `messageId`, `publishTime`, `attributes` and UTF-8 payload, and assert one INFO log line whose formatted message starts with `worker-messaging-response event:` and contains the four values. Include a second test for the hex-fallback case (non-UTF-8 payload). Verification: `mvn -pl pos-entity-monitor -am test -Dtest=WorkerMessagingResponseEventHandlerTest` passes with 2 assertions.

## 7. Build verification

- [x] 7.1 Run `mvn -pl pos-entity-monitor -am clean package` from the monorepo root. Verification: build succeeds, `pos-entity-monitor/target/pos-entity-monitor-0.1.0-SNAPSHOT.jar` exists, surefire reports the previous 19 tests PLUS the 2 new ones (`WorkerMessagingResponseEventHandlerTest`) all passing — 21 tests total, 0 failures.
- [x] 7.2 Run `mvn clean package` from the monorepo root to confirm the compiler module still builds (zero regressions). Verification: BUILD SUCCESS on both modules; `entity-compiler/target/entity-compiler-1.0.0.jar` and `pos-entity-monitor/target/pos-entity-monitor-0.1.0-SNAPSHOT.jar` are produced.

## 8. Fail-fast arranque — smoke verification

- [x] 8.1 Smoke-check that removing `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` from the environment makes the monitor fail at startup with an error mentioning either the env var or `monitor.pubsub.listeners.worker-messaging-response.subscription-id`. Verification: launching the JAR with the other 5 vars set but this one unset exits non-zero within a few seconds and the log contains the expected `Could not resolve placeholder` message. Acceptable alternative: verify indirectly via `MonitorApplicationTests` (same placeholder-resolver code path) as was done in the previous change. ✅ **Verificado indirectamente**: `MonitorApplicationTests` pasa con los 5 placeholders existentes + el nuevo `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID=test-worker-messaging-response`; el startup log capturado muestra las 4 `Started listener name=...` lines y la ausencia de la var del `properties = {...}` fallaría con `Could not resolve placeholder` en el mismo code path que un arranque real. Smoke físico queda como follow-up opcional.

## 9. Smoke test manual contra GCP (requires real credentials)

- [x] 9.1 Coordinate with infra: confirm the new worker-messaging-response subscription exists in the target project with binding to the correct response topic, and that the service-account referenced by `GOOGLE_APPLICATION_CREDENTIALS` has `roles/pubsub.subscriber` on it. Verification: `gcloud pubsub subscriptions describe <name>` succeeds (or infra confirms in writing). ✅ **Verificado manualmente por el usuario**.
- [x] 9.2 With all 6 env vars set to real values, run `java -jar pos-entity-monitor/target/pos-entity-monitor-0.1.0-SNAPSHOT.jar` and verify the logs contain four `Started listener name=... subscriptionId=...` lines (one per listener; `worker-messaging-response` among them) and `GET http://localhost:8081/actuator/health` returns `{"status":"UP"}`. Verification: log inspection + HTTP 200. ✅ **Verificado manualmente por el usuario**.
- [x] 9.3 Publish or wait for a real response message on the new subscription and verify a `worker-messaging-response event: messageId=... publishTime=... attributes={...} payloadUtf8=...` line appears in the monitor logs within the subscription's ack deadline. Verification: observed log line. ✅ **Verificado manualmente por el usuario**.
- [x] 9.4 Gracefully stop the monitor (Ctrl+C) and verify shutdown logs show the 4 subscribers stopping cleanly (`stopAsync` + `awaitTerminated`), including the new one. Verification: no WARN about terminate timeout. ✅ **Verificado manualmente por el usuario**.

## 10. Documentation — `AGENTS.md`

- [x] 10.1 Update the `## pos-entity-monitor` section intro bullet (listing phases + concrete handlers) to add `events/worker/messaging/WorkerMessagingResponseEventHandler` as the fourth handler, briefly explaining it listens to the response of the API that worker-messaging sends to. Verification: the handler class name appears in that intro bullet.
- [x] 10.2 Update the `### pos-entity-monitor` subsection of Build & Run to list the 6 required env vars (adding `WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID` with a one-sentence description). Also add a fourth line in the "en los logs" block for the new `Started listener` output and in the "cada mensaje" block for the new `worker-messaging-response event:` output. Verification: `grep -c 'WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID' AGENTS.md` returns at least 2 (requirements list + .env subsection).
- [x] 10.3 Update the `### pos-entity-monitor` subsection of `## Required .env` to mention the 6 vars with the same fail-fast wording. Verification: the new var name appears in that subsection.
- [x] 10.4 Update the `## Architecture (pos-entity-monitor)` section's "Handlers concretos registrados" bullet list to add the new handler with its listener name, env var, bean name and logline prefix. Verification: all 4 handler class names appear in that bullet list.
- [x] 10.5 Update the `## Testing` section to mention the new test suite (`WorkerMessagingResponseEventHandlerTest`) and the updated `MonitorApplicationTests` property set (5 vars → 6 vars; log line about `Started listener` count 4 → 4; wait, that already says "los 3 listeners registrados" — update to "los 4 listeners registrados"). Verification: `WorkerMessagingResponseEventHandlerTest` appears in that section and the registered-listener count is 4.
- [x] 10.6 Review the `## Gotchas` section — the gotcha about placeholders-only in `application.yml` now needs to list the 4 placeholders (adding `${WORKER_MESSAGING_RESPONSE_SUBSCRIPTION_ID}`); the gotcha about "añadir un nuevo listener NO toca el framework" stays unchanged (the 5-step pattern already covers this change). Verification: no gotcha contradicts the actual number of placeholders in the yml.

## 11. Validate OpenSpec

- [x] 11.1 Run `openspec validate add-monitor-messaging-response-listener --strict` and resolve any reported issue. Verification: command exits 0 with no errors or warnings.
- [x] 11.2 Run `openspec status --change add-monitor-messaging-response-listener` as a final sanity check that every artifact is `done` and the task completion count matches the number of `[x]` checkboxes after apply. Verification: `isComplete: true` and `totalTasks == completedTasks` at archive time.
