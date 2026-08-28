# Backend agent instructions

These instructions apply only to `backend/`. Before changing anything, inspect the nearby Kotlin, tests, Gradle build, `application.properties`, and relevant container or deployment files. The backend contains `identity` for local registration and Quarkus Security form authentication, `ratelimit` for Redis-backed API limits and MongoDB audit, `agent` for authenticated agent creation and editing, and `chat` for owned chats, user-message history, and independently persisted Agent Runs. `SINGLE` and `PARALLEL` execution exist; `SYNTHESIZE`, Groups, user-owned Connections, persisted Tool Calls, and Synthesis Runs do not yet exist. Keep work in the backend unless the task explicitly requires coordinated frontend or repository-root changes.

## Project layout

- `build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`, and the Gradle Wrapper define the Kotlin/Quarkus build. Use the wrapper rather than an assumed system Gradle.
- `src/main/kotlin/com/takeres/janus/backend/BackendBootstrap.kt` remains only a compilation anchor. `src/main/kotlin/com/takeres/janus/identity/`, `src/main/kotlin/com/takeres/janus/ratelimit/`, `src/main/kotlin/com/takeres/janus/agent/`, and `src/main/kotlin/com/takeres/janus/chat/` are capability-first DDD modules with domain, application, infrastructure, and versioned REST presentation boundaries where required by the capability.
- `src/main/resources/application.properties` configures Quarkus, authentication, PostgreSQL, Flyway, MongoDB, Redis-backed rate limits, OpenAPI/Swagger UI, health, OpenTelemetry, asynchronous Agent Run execution, Azure Service Bus, and the Codex app-server client.
- `src/main/resources/db/migration/` is the Flyway location. `V1` creates user accounts, `V2` agents and connector-code relations, `V3`/`V5` evolve agent instructions, `V4` owned chats and user messages, `V6` Agent Runs and their transactional outbox, `V7` provider execution provenance constraints, `V8` per-run connector snapshots and MCP tool policy, and `V9` resumable provider-thread metadata. Treat every applied migration as immutable regardless of whether an intermediate version was later superseded.
- `src/test/kotlin/` contains all tests, organized capability-first like production code. Docker-dependent tests live in an `integration` package beside the owning module and use the JUnit `integration` tag; cross-module infrastructure tests use the root `com.takeres.janus.integration` package.
- `src/main/docker/Dockerfile.dev` supports Compose live reload; `Dockerfile.jvm` uses a JDK 25 builder stage and packages the Quarkus fast-jar into a separate runtime stage without requiring host Java or Gradle.
- `compose.yaml` defines the local backend, PostgreSQL, MongoDB, Redis, OpenTelemetry Collector, Azure Service Bus Emulator, and its SQL Server dependency. The `janus-backend-build` volume isolates generated dev-mode output from the bind-mounted source tree. `infra/otel/` contains collector configuration, `infra/servicebus/` the local queue definition and execution setup, and `infra/codex/` the safe host-side Codex app-server launcher.
- `helm/janus-backend/` and `infra/k3s/` contain the existing self-contained backend development chart and local k3s scripts. The chart deploys the backend, PostgreSQL, MongoDB, Redis, and OpenTelemetry Collector; it does not deploy the Service Bus/Codex execution path or the frontend. Do not invent additional Kubernetes infrastructure or represent this setup as production-ready.

## Commands

Run commands from `backend/`. The project uses the Gradle 9.5.0 Wrapper, Kotlin 2.4.0, and a JDK/JVM 25 toolchain.

- Develop with local Gradle and execution disabled: start dependencies with `docker compose up -d janus-postgresql janus-mongodb janus-redis janus-otel-collector`, then run `./gradlew --no-configuration-cache --console=plain quarkusDev`.
- Develop the full backend execution stack in containers: complete the EULA, capability-token, host Codex app-server, and MCP prerequisites in `infra/servicebus/README.md`, then run `docker compose up --build`.
- Stop the stack while preserving data: `docker compose down`.
- Run regular tests: `./gradlew test`.
- Run Docker-dependent infrastructure tests: `./gradlew integrationTest`.
- Run static analysis: `./gradlew detekt`.
- Check Kotlin formatting: `./gradlew ktlintCheck`.
- Apply ktlint formatting fixes: `./gradlew ktlintFormat`.
- Build the Quarkus application: `./gradlew quarkusBuild`.
- Run the standard Gradle build: `./gradlew build`.
- Match CI test execution: `./gradlew --no-daemon test integrationTest`.
- Build the packaged image entirely in Docker: `docker build --file src/main/docker/Dockerfile.jvm --tag janus-backend:dev .`.
- Validate the chart: `helm lint helm/janus-backend`.

`Makefile` provides Docker-based aliases for these established commands, so its
default workflow does not require a host JDK. Run `make help` for the complete
list; common targets are `make dev`, `make up-build`, `make lint`, `make format`,
`make check`, `make build`, and `make image`. `make integration-test` mounts the
host Docker socket only into its one-off runner so Testcontainers can launch
sibling containers. Containerized Gradle commands keep their project cache in
`/tmp/janus-gradle-project-cache` so the bind-mounted host `.gradle` locks and
permissions cannot leak between short-lived containers. Their generated
`build/` output also uses an anonymous one-off volume; `make image` is the
persistent packaged artifact workflow. Keep all other targets away from the
Docker socket and keep the wrappers from moving build logic out of Gradle or
Compose.

Detekt 2 and the ktlint Gradle plugin provide the established static-analysis and formatting workflow. `check`/`build` run the non-mutating verification tasks; use `ktlintFormat` only when source formatting changes are intended. Kotlin official style is configured through `kotlin.code.style=official`.

## Kotlin and Quarkus conventions

- Use Kotlin official style, four-space indentation, idiomatic null safety, and the configured JDK/JVM 25 target. Keep Gradle changes in Kotlin DSL.
- Retain the `com.takeres.janus` namespace and follow the closest established module package once business code exists. Do not infer a detailed naming convention from the bootstrap anchor.
- Prefer constructor injection and small, explicit CDI beans when Quarkus-managed components are needed. Keep framework annotations at the appropriate boundary rather than leaking them into domain code.
- The all-open plugin already covers `@ApplicationScoped`, JPA `@Entity`, JAX-RS `@Path`, and `@QuarkusTest`; do not work around Kotlin final classes without first checking this configuration.
- Use the installed Quarkus REST/Jackson and SSE APIs, PostgreSQL and MongoDB Panache, Redis client, health, OpenAPI, OpenTelemetry, and Azure Service Bus SDK rather than introducing parallel frameworks for the same responsibility.
- Keep transport DTOs separate from persistence models and domain objects. Do not expose Panache entities directly as REST contracts.
- Preserve Quarkus profile-specific configuration and environment overrides. When adding configuration, use established Quarkus property naming and update all affected local, Compose, Helm, documentation, and test profiles.
- Preserve trace/span correlation in logging and the existing OTLP path when changing observability. The current collector only debug-exports local telemetry; do not claim a production telemetry backend exists.

## Modular DDD direction

- Organize future business code by real business module or capability first, not by a repository-wide technical layer.
- Within a module, introduce `domain`, `application`, `infrastructure`, and `presentation` or `presentation.rest` only when a concrete use case needs them. Do not create empty packages, architecture interfaces, placeholder classes, or migrations merely to complete this shape.
- `domain` owns business rules and should remain independent of Quarkus, REST, and persistence concerns.
- `application` coordinates use cases and defines the ports required by the domain or use case.
- `infrastructure` implements persistence and external-system adapters.
- `presentation`/`rest` owns JAX-RS endpoints, transport DTOs, validation at the transport boundary, and mapping to application inputs and outputs.
- Dependencies point inward. Keep module boundaries explicit, avoid a generic shared dumping ground, and share code only when a real cross-module concept has emerged.
- PostgreSQL versus MongoDB ownership must follow the use case and consistency/query needs. Do not duplicate authoritative state across both stores without an explicit design.

## Databases and migrations

- PostgreSQL schema management is `none`; Flyway migrations are enabled at startup for dev and prod. Do not switch to ORM-generated schema management.
- Put PostgreSQL SQL migrations in `src/main/resources/db/migration/` using Flyway's versioned naming convention, for example `V1__create_feature_table.sql`. Add the first migration only with the first feature that needs it.
- Treat an applied migration as immutable; add a new forward migration for subsequent changes. Keep migrations deterministic and review destructive data changes explicitly.
- Add persistence tests for queries, mappings, constraints, and migrations affected by a change. Use PostgreSQL-compatible SQL rather than assuming an in-memory database behaves identically.
- Flyway manages PostgreSQL only. No MongoDB migration framework or established document/index migration convention exists; do not invent one or imply that Flyway covers MongoDB. Introduce such tooling only with a concrete requirement.

## Agent execution, transport, and streaming

- Adding a `SINGLE` or `PARALLEL` message creates one independently tracked Agent Run per explicitly selected owned Agent and one transactional outbox record per run. Keep message persistence, run snapshots, selection order, ownership, and outbox creation atomic. `SYNTHESIZE` must remain rejected until a separate persisted Synthesis Run and its provenance are implemented.
- PostgreSQL is the source of truth for messages, Agent Runs, lifecycle state, provider thread/turn IDs, outputs, failures, connector snapshots, and unpublished outbox work. Azure Service Bus transports only durable run IDs; never use the queue as history, token storage, or proof that execution succeeded.
- Service Bus delivery is at least once. Keep the consumer idempotent, claim only queued runs transactionally, and preserve retryable unpublished outbox rows. Session IDs use `chat:<chat UUID>:agent:<agent UUID>` so runs for the same Agent in the same Chat execute serially while unrelated sessions remain concurrent; coordinate changes with `infra/servicebus/Config.json` and its documentation.
- Each Agent Run has its own `QUEUED`, `RUNNING`, `COMPLETED`, `FAILED`, or `CANCELLED` lifecycle and may retain partial output on failure. Do not collapse sibling runs into an all-or-nothing message state. A newer run may supersede and interrupt older queued/running work for the same selected Agent without rewriting the older run's history.
- `CodexAppServerClient` talks to the host Codex app-server over an authenticated WebSocket, uses the isolated configured workspace, `approvalPolicy=never`, and a read-only sandbox. The first run for an `(owner, Chat, Agent)` context starts a persistent Codex thread and later eligible runs resume its recorded provider thread; never substitute names for stable IDs or resume a thread outside that ownership context.
- Connector codes are snapshotted onto each run and currently map only `KOSIK` and `ROHLIK` to a fail-closed Codex MCP allow-list. Selected MCP servers are enabled and required; unselected known servers and all Codex Apps remain disabled. This is execution metadata, not the future user-owned Connection model, and current code does not persist individual Tool Calls. Do not describe connector configuration or raw MCP output as proof of an external action.
- Authenticated clients receive live Agent Run updates from `/api/v1/chats/{uuid}/events` as SSE after server-side chat ownership validation and a Redis-backed connection lease. The current `AgentRunEventStream` is an in-process broadcast, not a durable or cross-replica event bus; persisted REST state remains authoritative, and Service Bus must not be reused for browser streaming.
- Keep external Codex, Service Bus, and MCP systems behind the existing ports/adapters. Ordinary tests must use deterministic fakes or protocol fixtures and must not require real customer credentials, cloud infrastructure, or external MCP services.

## Authentication, authorization, and rate limits

- Quarkus form authentication stores the session in an encrypted `HttpOnly`, `SameSite=Strict` cookie, and unannotated JAX-RS endpoints are denied. Preserve explicit endpoint authentication and server-side ownership checks; knowing a Chat, Agent, Message, or Run UUID is never authorization.
- Redis-backed limits protect registration, login attempts/failures, agent mutations, chat messages, and concurrent SSE connections. Protected decisions fail closed when Redis is unavailable. Keep policy selection at the owning application/HTTP boundary rather than relying on the frontend.
- Rate-limit subjects stored in Redis are HMAC-pseudonymized. MongoDB audit is best effort, uses a TTL index, and must not contain raw IP addresses, e-mail addresses, passwords, cookies, request bodies, credentials, or secrets. Review trusted-proxy configuration before accepting forwarded client addresses.

## Testing conventions

- Use JUnit Jupiter APIs (`org.junit.jupiter.*`, the test API style introduced with JUnit 5) through the current `quarkus-junit` integration. Quarkus 3.38 supplies its supported JUnit runtime, documented here as JUnit 6; do not independently pin or downgrade JUnit.
- Keep all tests in `src/test/kotlin/` and mirror the production capability/package where one owns the behavior. Use `@QuarkusTest` and REST Assured when the Quarkus runtime or HTTP boundary is part of the behavior under test.
- Put tests that require real PostgreSQL, MongoDB, Redis, or other Docker infrastructure in the owning module's `integration` package, annotate them with JUnit's `@Tag("integration")`, and use Testcontainers where appropriate. Cross-module infrastructure checks belong in `com.takeres.janus.integration`. Match the existing descriptive backtick test names.
- The regular `test` task excludes the `integration` tag. The separate `integrationTest` task selects that tag from the same test source set, is not pulled in by `build`, and CI invokes it explicitly. The current container smoke test uses `disabledWithoutDocker = true`, so report a Docker-driven skip rather than presenting it as executed coverage.
- Add focused tests for business rules, use cases, adapters, REST behavior, and regressions at the narrowest useful level. Do not require external shared services for ordinary unit tests.
- For execution changes, cover per-recipient run creation, ownership, lifecycle transitions, transactional outbox behavior, duplicate delivery/idempotency, failure with retained partial output, superseding/interruption, provider-thread provenance and resume boundaries, MCP allow-list construction, and SSE owner filtering as applicable. Keep source Agent Runs independently observable even when sibling runs fail or finish out of order.

## Docker, deployment, and naming

- `Dockerfile.dev` uses Gradle/JDK 25 and starts `quarkusDev`. `Dockerfile.jvm` runs `quarkusBuild` with the repository Wrapper in a Temurin JDK 25 builder stage, copies only `build/quarkus-app` into the runtime stage, and runs as non-root UID 185.
- Preserve Compose health checks, dependency readiness, the isolated backend build volume, named database volumes, loopback-only Service Bus/Redis host bindings, and the named network. Never run `docker compose down --volumes` unless deletion of local database and emulator data is explicitly intended.
- Backend-owned Docker images, containers, Compose services, volumes, networks, and Kubernetes/Helm resources must use the `janus-*` naming convention. Existing examples include `janus-backend`, `janus-postgresql`, `janus-mongodb`, `janus-redis`, `janus-servicebus-emulator`, `janus-otel-collector`, and `janus-backend-network`.
- Keep names coordinated across Quarkus configuration, Compose, Docker tags, the Helm chart, scripts, and documentation. The chart schema requires `fullnameOverride` to match `^janus-[a-z0-9-]+$`.
- Preserve the security contexts, probes, resource settings, and value schema already present in the Helm chart. The chart is a backend development deployment and currently leaves Agent Run execution disabled because Service Bus and Codex app-server are outside its scope. Run local k3s install/deploy scripts only when the task explicitly concerns that environment; `infra/k3s/install.sh` is privileged and invokes the official installer.

## Configuration and secrets

- `.env.example` is a local-development template. Real `.env` and `.env.*` files are ignored; never commit credentials or copy local values into source.
- Values such as `janus-dev-only` in `application.properties`, Compose, and Helm are isolated-development defaults only. Override both database passwords and other sensitive values for every shared or non-local deployment.
- Use the existing environment/property and Helm Secret paths. Compose-facing inputs currently use `JANUS_*` names and map them to Quarkus configuration; application runtime overrides also follow Quarkus conventions. Follow the adjacent file rather than forcing one prefix onto every layer.
- The Codex capability token stays in an ignored host file and is mounted read-only into the backend. Never put it, MCP OAuth credentials, the Service Bus connection string, database/cache passwords, or session/audit keys in frontend code, persisted run history, audit documents, logs, error responses, or committed configuration. Janus must not initiate MCP login or silently fall back when an allowed server requires reauthentication.
- Keep execution configuration coordinated across `application.properties`, Compose, `infra/servicebus/`, `infra/codex/`, tests, and documentation. Execution is disabled by default for normal local/unit-test startup and enabled by the complete Compose workflow only when its prerequisites are present.
- Do not invent a secrets manager, production overlay, or configuration service in unrelated work. If a task introduces one, update validation and documentation with the implementation.

## Required validation

- For Kotlin or Gradle changes, run `./gradlew detekt ktlintCheck`, focused tests, `./gradlew test`, and the appropriate build (`./gradlew build` or `./gradlew quarkusBuild`).
- For PostgreSQL, MongoDB, Redis, Testcontainers, Compose, or container integration changes, also run `./gradlew integrationTest` with Docker available.
- For Agent Run, outbox, Service Bus, Codex, MCP policy, cancellation, or SSE changes, run the focused execution/transport tests in addition to the regular suite. Exercise the full local path only when its EULA, host app-server, capability token, and MCP prerequisites are available; otherwise report that boundary explicitly rather than claiming an end-to-end run.
- For `Dockerfile.jvm`, build the image directly; no host Gradle build is required. For Compose changes, run `docker compose config` and exercise the affected service when practical.
- For Helm changes, run `helm lint helm/janus-backend`; validate or deploy against k3s only when that environment is within task scope.
- CI runs `./gradlew --no-daemon detekt ktlintCheck`, `./gradlew --no-daemon test integrationTest`, `./gradlew --no-daemon build`, and `docker build --file src/main/docker/Dockerfile.jvm --tag janus-backend:ci .`.
- Do not consider work complete while a relevant check is failing. State clearly which Docker-, Helm-, or environment-dependent checks were unavailable or skipped.

Avoid unrelated cleanup, generated-output edits, dependency churn, or architecture/infrastructure additions outside the requested backend work.
