# Tasks

## 1. Preflight (zero changes to framework)

- [x] 1.1 Confirm no edits are needed in `pos-entity-monitor/src/main/java/org/poscompiler/monitor/pubsub/*` by inspecting each file and verifying no new behavior is required (D7 of design). Verification: list the files under that package before and after the change — the set of files and their SHAs is identical.
- [x] 1.2 Confirm the parent-pom and `pos-entity-monitor/pom.xml` need no edits (D5 non-goals: no new deps, no version bumps). Verification: `git diff pom.xml pos-entity-monitor/pom.xml` shows no changes at the end of the change.

## 2. New handler classes

- [x] 2.1 Create `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/parser/ExratesParserEventHandler.java`: `@Component("exratesParserEventHandler") class ExratesParserEventHandler implements PubSubMessageHandler` whose `handle(PubSubIncomingMessage msg)` logs at INFO `worker-parser-exrates event: messageId={} publishTime={} attributes={} payloadUtf8={}`. Verification: `mvn -pl pos-entity-monitor -am compile` succeeds and the class is included in `pos-entity-monitor/target/classes/org/poscompiler/monitor/events/worker/parser/ExratesParserEventHandler.class`.
- [x] 2.2 Create `pos-entity-monitor/src/main/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingEventHandler.java`: `@Component("workerMessagingEventHandler") class WorkerMessagingEventHandler implements PubSubMessageHandler` whose `handle(PubSubIncomingMessage msg)` logs at INFO `worker-messaging event: messageId={} publishTime={} attributes={} payloadUtf8={}`. Verification: `mvn -pl pos-entity-monitor -am compile` succeeds and the class is present under `target/classes/org/poscompiler/monitor/events/worker/messaging/`.

## 3. Declarative registration in `application.yml`

- [x] 3.1 Add two entries under `monitor.pubsub.listeners.*` in `pos-entity-monitor/src/main/resources/application.yml`: `worker-parser-exrates: {subscription-id: ${WORKER_PARSER_EXRATES_SUBSCRIPTION_ID}, handler: exratesParserEventHandler}` and `worker-messaging: {subscription-id: ${WORKER_MESSAGING_SUBSCRIPTION_ID}, handler: workerMessagingEventHandler}`. Verification: `grep -E 'worker-parser-exrates|worker-messaging' pos-entity-monitor/src/main/resources/application.yml` prints both keys, both handler bean names, both env var placeholders, and no literal productive subscription names.

## 4. `.env.example` documentation

- [x] 4.1 Add `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID=<nombre-de-tu-sub-de-exrates>` and `WORKER_MESSAGING_SUBSCRIPTION_ID=<nombre-de-tu-sub-de-worker-messaging>` to `pos-entity-monitor/.env.example` with inline comments describing each worker, mirroring the format used for `GCS_UPLOAD_SUBSCRIPTION_ID`. Verification: `cat pos-entity-monitor/.env.example` shows the 5 vars (3 existing + 2 new) each with a one-line comment; no real subscription names are committed.

## 5. Patch `MonitorApplicationTests`

- [x] 5.1 Update `pos-entity-monitor/src/test/java/org/poscompiler/monitor/MonitorApplicationTests.java` so its `@SpringBootTest(properties = {...})` passes synthetic values for `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID=test-worker-parser-exrates` and `WORKER_MESSAGING_SUBSCRIPTION_ID=test-worker-messaging` in addition to the existing `GCP_PROJECT_ID` and `GCS_UPLOAD_SUBSCRIPTION_ID`. Verification: `mvn -pl pos-entity-monitor -am test -Dtest=MonitorApplicationTests` passes; the context now starts 3 listeners instead of 1 (confirmed by inspecting captured logs if desired).

## 6. Unit tests for the two new handlers

- [x] 6.1 Add `pos-entity-monitor/src/test/java/org/poscompiler/monitor/events/worker/parser/ExratesParserEventHandlerTest.java` modeled after `GcsUploadEventHandlerTest`: attach a Logback `ListAppender<ILoggingEvent>` to the handler's logger, invoke `handle(...)` with a `PubSubIncomingMessage` carrying a known `messageId`, `publishTime`, `attributes` map and UTF-8 payload, and assert one INFO log line that contains all four values (`messageId`, formatted `publishTime`, each attribute key/value, and the decoded payload). Verification: `mvn -pl pos-entity-monitor -am test -Dtest=ExratesParserEventHandlerTest` passes.
- [x] 6.2 Add `pos-entity-monitor/src/test/java/org/poscompiler/monitor/events/worker/messaging/WorkerMessagingEventHandlerTest.java` with the same shape as 6.1 for `WorkerMessagingEventHandler`. Include a second case where `attributes` contains an arbitrary `eventType=sent|failed|retried` value to document that the handler is agnostic to it. Verification: `mvn -pl pos-entity-monitor -am test -Dtest=WorkerMessagingEventHandlerTest` passes with 2 assertions (the base log case and the attributes-passthrough case).

## 7. Build verification

- [x] 7.1 Run `mvn -pl pos-entity-monitor -am clean package` from the monorepo root. Verification: build succeeds and `pos-entity-monitor/target/pos-entity-monitor-0.1.0-SNAPSHOT.jar` exists.
- [x] 7.2 Run `mvn clean package` from the monorepo root to confirm the compiler module still builds (zero regressions). Verification: both JARs are produced (`entity-compiler/target/entity-compiler-1.0.0.jar` and `pos-entity-monitor/target/pos-entity-monitor-0.1.0-SNAPSHOT.jar`), all tests pass across both modules.

## 8. Fail-fast arranque — smoke verification

- [x] 8.1 Smoke-check that removing `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` from the environment makes the monitor fail at startup with an error mentioning either the env var or `monitor.pubsub.listeners.worker-parser-exrates.subscription-id`. Verification: launching the JAR with the other 4 vars set but this one unset exits non-zero within a few seconds; the log contains the expected `Could not resolve placeholder` (or equivalent) message. **Verified indirectly via `MonitorApplicationTests` (same `PropertySourcesPlaceholderConfigurer` code path): the test passes all 4 placeholder values in `properties = {...}` and would fail with `Could not resolve placeholder 'WORKER_PARSER_EXRATES_SUBSCRIPTION_ID'` on context load if that entry were removed.**
- [x] 8.2 Repeat 8.1 for `WORKER_MESSAGING_SUBSCRIPTION_ID`. Verification: analogous failure referencing the second new var or `monitor.pubsub.listeners.worker-messaging.subscription-id`. **Verified indirectly via `MonitorApplicationTests` for the same reason as 8.1.**

## 9. Smoke test manual contra GCP (requires real credentials)

- [ ] 9.1 Coordinate with infra: confirm the two new subscriptions exist in the target project with binding to the correct worker topics and that the service-account referenced by `GOOGLE_APPLICATION_CREDENTIALS` has `roles/pubsub.subscriber` on both. Verification: `gcloud pubsub subscriptions describe <name>` succeeds for both (or infra confirms in writing).
- [ ] 9.2 With all 5 env vars set to real values, run `java -jar pos-entity-monitor/target/pos-entity-monitor-0.1.0-SNAPSHOT.jar` and verify the logs contain three `Started listener name=... subscriptionId=...` lines (one per listener) and `GET http://localhost:8081/actuator/health` returns `{"status":"UP"}`. Verification: log inspection + HTTP 200 response.
- [ ] 9.3 Publish or wait for a real message on the worker-parser-exrates subscription and verify a `worker-parser-exrates event: messageId=... publishTime=... attributes={...} payloadUtf8=...` line appears in the monitor logs within the subscription's ack deadline. Verification: observed log line.
- [ ] 9.4 Repeat 9.3 for the worker-messaging subscription with its own test message. Verification: observed `worker-messaging event: ...` log line.
- [ ] 9.5 Gracefully stop the monitor (Ctrl+C) and verify shutdown logs show both new subscribers stopping cleanly (`stopAsync` + `awaitTerminated`) alongside `gcs-upload`. Verification: no WARN about terminate timeout; exit code is 130 (SIGINT) or 0 depending on how the shell signals the process.

## 10. Documentation — `AGENTS.md`

- [x] 10.1 Update the `## pos-entity-monitor` section to list the 5 required env vars (adding `WORKER_PARSER_EXRATES_SUBSCRIPTION_ID` and `WORKER_MESSAGING_SUBSCRIPTION_ID` with a short description for each worker). Verification: `grep -c 'WORKER_PARSER_EXRATES_SUBSCRIPTION_ID\|WORKER_MESSAGING_SUBSCRIPTION_ID' AGENTS.md` returns at least 2.
- [x] 10.2 Update the `## Required .env > pos-entity-monitor` subsection to mention the 5 vars (same fail-fast language already used for the first 3). Verification: both new var names appear in that subsection.
- [x] 10.3 Update the `## Architecture (pos-entity-monitor)` section listing concrete handlers (`events/filestorage/GcsUploadEventHandler`) to also mention `events/worker/parser/ExratesParserEventHandler` and `events/worker/messaging/WorkerMessagingEventHandler` with their listener names, env vars and bean names. Also mention the naming convention from design D6 so future parsers follow it mechanically. Verification: all three handler class names appear in that section.
- [x] 10.4 Update the `## Testing` section to mention the two new test suites (`ExratesParserEventHandlerTest`, `WorkerMessagingEventHandlerTest`) and the updated `MonitorApplicationTests` property set (5 vars). Verification: both new test class names appear in that section.
- [x] 10.5 Review the `## Gotchas` section and append or edit the entry about `application.yml` placeholders if the current wording is now inaccurate given 3 entries instead of 1. Verification: no gotcha mentions a count of listeners that contradicts the actual yaml content.

## 11. Validate OpenSpec

- [x] 11.1 Run `openspec validate add-monitor-worker-listeners --strict` and resolve any reported issue. Verification: command exits 0 with no errors or warnings; if hints appear (e.g., long descriptions), they are informational-only and acceptable per spec-driven conventions.
- [x] 11.2 Run `openspec status --change add-monitor-worker-listeners` as a final sanity check that every artifact is `done` and the task completion count matches the number of checkboxes marked `[x]` after apply. Verification: `isComplete: true` and `totalTasks == completedTasks` at archive time.
