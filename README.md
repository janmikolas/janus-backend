# Janus backend

This repository provides the backend and infrastructure foundation for local
development and deployments to a development environment. Its first modular
DDD slices are local user registration/authentication, authenticated agent
creation and editing, and owned chats with user-message history. `SINGLE` and
`PARALLEL` messages now create independently persisted Agent Runs, dispatch
them through a transactional outbox and local Service Bus emulator, execute
them through the host Codex app-server, and stream their state over SSE.
Synthesis remains intentionally absent.

## Technology stack

- Eclipse Temurin / OpenJDK 25 LTS
- Kotlin 2.4.0
- Quarkus 3.38.3
- Gradle 9.5.0 with the Kotlin DSL and Gradle Wrapper
- Detekt 2.0.0-alpha.6, ktlint Gradle plugin 14.2.0, and ktlint 1.8.0
- PostgreSQL 18.6 with Flyway
- MongoDB 8.3.2
- Redis 8.8.2 for distributed API rate limits and SSE connection leases
- SmallRye OpenAPI and Swagger UI
- Quarkus Security with the Jakarta Persistence identity provider
- OpenTelemetry Collector 0.159.0
- SmallRye Health
- JUnit Jupiter API, Quarkus test support, and Testcontainers 2.0.5
- Docker Compose, k3s 1.36.3, and a self-contained Helm chart

### A note about JUnit

Quarkus 3.31 and later use JUnit 6 while retaining the familiar Jupiter API
under `org.junit.jupiter.*`. The current integration is provided by
`quarkus-junit`. Pinning the project to JUnit 5 would require the unsupported
Quarkus 3.30 line, so this setup uses the current, fully supported combination.

## Local development with Docker

You can create a local environment file and adjust the development defaults if
needed:

```sh
cp .env.example .env
```

Start the complete stack with Quarkus live reload enabled:

```sh
docker compose up --build
```

Agent execution also uses the local Azure Service Bus Emulator and a
host-side Codex app-server. Before the first full start, explicitly accept the
emulator and SQL Server development licenses in `.env`, generate a local Codex
capability token, and start the authenticated WebSocket listener on the host.
The complete setup, security boundaries, and health check are documented in
[`infra/servicebus/README.md`](infra/servicebus/README.md). The emulator is a
local development/test transport only; PostgreSQL remains the source of truth.
Compose enables Janus's per-run MCP allow-list with
`JANUS_CODEX_MCP_ENABLED=true`; the host process still starts with every known
MCP server and Codex App disabled until a run explicitly selects it.

All project Docker images, containers, services, volumes, and the network use
the `janus-` prefix. The default endpoints are:

- application: <http://localhost:8080>
- registration: `POST http://localhost:8080/api/v1/auth/registrations`
- login: `POST http://localhost:8080/api/v1/auth/sessions`
- current user: `GET http://localhost:8080/api/v1/auth/me`
- list agents: `GET http://localhost:8080/api/v1/agents`
- create agent: `POST http://localhost:8080/api/v1/agents`
- update agent: `PUT http://localhost:8080/api/v1/agents/{uuid}`
- list/create chats: `GET|POST http://localhost:8080/api/v1/chats`
- chat detail/rename/delete: `GET|PUT|DELETE http://localhost:8080/api/v1/chats/{uuid}`
- add a user message: `POST http://localhost:8080/api/v1/chats/{uuid}/messages`
- health checks: <http://localhost:8080/q/health>
- OpenAPI document: <http://localhost:8080/q/openapi>
- Swagger UI: <http://localhost:8080/q/swagger-ui>
- OpenTelemetry OTLP/gRPC: `localhost:4317`
- OpenTelemetry OTLP/HTTP: `localhost:4318`
- local Service Bus AMQP: `127.0.0.1:5672`
- local Service Bus health: <http://127.0.0.1:5300/health>
- Redis: `127.0.0.1:6379` (password required; local development only)

Stop the stack with:

```sh
docker compose down
```

Named volumes are retained by default. Run `docker compose down --volumes`
only when you intentionally want to delete all local database data.

The backend `Makefile` runs the established Gradle commands in the development
Docker image, so only Make and Docker are required on the host:

```sh
make help
make up-build
make lint
make test
make build
make down
```

`make integration-test` mounts the host Docker socket into its one-off test
runner so Testcontainers can start sibling PostgreSQL, MongoDB, and Redis containers.
The regular development service does not receive Docker socket access.

## Local development with Gradle

A full JDK 25 installation is required; a JRE alone is not sufficient. You can
run the databases and telemetry collector in Docker while starting Quarkus
directly through Gradle:

```sh
docker compose up -d janus-postgresql janus-mongodb janus-redis janus-otel-collector
./gradlew --no-configuration-cache --console=plain quarkusDev
```

Run the application smoke test and create the production build with:

```sh
./gradlew detekt ktlintCheck
./gradlew test
./gradlew quarkusBuild
```

Apply ktlint's automatic formatting fixes with:

```sh
./gradlew ktlintFormat
```

Integration tests are co-located with their modules under
`src/test/kotlin/com/takeres/janus/**/integration` and selected by the JUnit
`integration` tag. The dedicated task starts real PostgreSQL, MongoDB, and Redis
instances through Testcontainers. The container smoke test is skipped
automatically when Docker is not available:

```sh
./gradlew integrationTest
```

## JVM container image

The packaged JVM image uses a multi-stage Docker build. The builder stage runs
the repository Gradle Wrapper with JDK 25 and the runtime stage contains only
the resulting Quarkus application. A host with Docker does not need Java,
Gradle, or a pre-existing `build/` directory:

```sh
docker build --file src/main/docker/Dockerfile.jvm --tag janus-backend:dev .
```

`src/main/docker/Dockerfile.dev` powers the Docker Compose live-reload workflow.
`src/main/docker/Dockerfile.jvm` independently builds and creates the packaged
runtime image. The local Gradle and IntelliJ workflow remains available when a
host JDK 25 installation is present.

Compose keeps generated dev-mode output in the `janus-backend-build` volume.
Only source files are bind-mounted from the host, preventing container and host
Gradle caches or build artifacts from conflicting over file ownership.

## k3s and Helm

The pinned local k3s installer is available at `infra/k3s/install.sh`. It invokes
the official privileged k3s installer, so review the script before running it:

```sh
sudo ./infra/k3s/install.sh
./infra/k3s/deploy.sh
```

The deployment script builds the application and JVM image, imports the image
into the separate k3s containerd image store, and runs `helm upgrade --install`
in the `janus-dev` namespace.

You can also work with the chart directly:

```sh
helm lint helm/janus-backend
helm upgrade --install janus-backend helm/janus-backend \
  --namespace janus-dev \
  --create-namespace \
  --wait
```

The chart is self-contained for development use and deploys the backend,
PostgreSQL, MongoDB, Redis, and OpenTelemetry Collector. Its default credentials are
intended only for isolated local environments and must be replaced in any
shared deployment.

## Identity API

Registration accepts JSON with `email` and `password`. Login uses the Quarkus
form authentication contract (`application/x-www-form-urlencoded`) and stores
the authenticated identity in an encrypted, HttpOnly cookie. The Vue frontend
performs registration followed by login so a new user enters the application
immediately. The registration transaction also creates two owned starter
agents: `Košík` with the `KOSIK` connector and `Rohlík` with the `ROHLIK`
connector.

The session-cookie encryption key is configured through
`JANUS_AUTH_SESSION_ENCRYPTION_KEY`. The checked-in value is for isolated local
development only and must be replaced in every shared environment.

## API rate limits and audit

Redis-backed sliding windows enforce one registration per client IP every 30
seconds, one login attempt per client IP every 20 seconds, and at most five
failed passwords per normalized login identity per minute. Authenticated users
can create at most 20 agents per minute, update one specific agent at most 30
times per minute, and submit at most 30 chat messages per minute. Each user may
hold at most three concurrent SSE connections; renewable two-minute leases are
released on disconnect and expire after a crashed process.

Rejected HTTP requests return `429 Too Many Requests`, a `Retry-After` header,
and the `rate_limit_exceeded` error code. Protected operations fail closed with
`503 rate_limit_unavailable` when Redis cannot make an allow/deny decision.
Redis stores only HMAC-pseudonymized subjects. Decisions and SSE lease lifecycle
events are written best-effort to MongoDB collection `rate_limit_audit_events`,
which has a 30-day TTL index and never receives raw IP addresses, e-mail
addresses, passwords, cookies, or request bodies. Override
`JANUS_REDIS_PASSWORD` and `JANUS_RATE_LIMIT_AUDIT_HASH_KEY` outside isolated
local development. When a reverse proxy is introduced, configure Quarkus to
trust forwarded client addresses only from that proxy; otherwise all clients
behind it intentionally share the proxy's IP bucket.

## Agents API

Authenticated users can list, create, and update only their own agents. The
JSON contract contains `uuid`, `name`, `instructions`, and `connectorCodes`;
the supported connector codes are currently `KOSIK` and `ROHLIK`, including
both on one agent. Custom `instructions` are optional and use an empty string
when disabled. The public UUID is distinct from the internal numeric
database key. Creating or updating an agent and its `agent_connector` rows is
one transaction. Connector codes are configuration metadata only; they do not
replace authorization of a future user-owned Connection or tool call.

## Chats API

Authenticated users can create, list, read, rename, and delete only their own
chats and add user messages to them. Each message stores its text, creation
time, execution mode (`SINGLE`, `PARALLEL`, or `SYNTHESIZE`), and an ordered
relational selection of owned agent IDs. Public contracts expose only UUIDs;
PostgreSQL relations use internal numeric keys. `SINGLE` and `PARALLEL` create
one independently tracked Agent Run per selected recipient plus a transactional
outbox row. The local Service Bus consumer executes those runs through the
host Codex app-server and SSE streams persisted run snapshots to the owning
chat. The first run for a `(Chat, Agent)` pair starts a persistent Codex thread;
later runs resume that same thread. Service Bus sessions serialize those runs
while different Agents and Chats can still execute concurrently. `SYNTHESIZE`
is explicitly rejected until a separate Synthesis Run is implemented. Each run
translates its persisted `KOSIK`/`ROHLIK` connector codes into a fail-closed
Codex MCP allow-list; selected servers are enabled and required, while
unselected servers and all Codex Apps remain disabled. This is not yet the
user-owned Connection or persisted Tool Call audit model.

## Database migrations

Flyway is configured to load migrations from
`src/main/resources/db/migration`. `V1__create_user_accounts.sql` owns the first
PostgreSQL schema for the identity module, `V2__create_agents.sql` adds the
owned agents and `agent_connector` relation, and
`V4__create_chats_and_user_messages.sql` adds owned chats, messages, and their
relational agent selections. `V5__allow_blank_agent_instructions.sql` makes
custom agent instructions optional. `V6__create_agent_runs_and_outbox.sql`
adds Agent Run lifecycle/provenance and the transactional dispatch outbox.
`V7__require_agent_run_provider_ids_together.sql` enforces paired provider
thread/turn provenance without changing the already-applied `V6` migration.
`V8__snapshot_agent_run_connectors.sql` preserves the run's connector policy,
and `V9__mark_resumable_agent_run_threads.sql` distinguishes new persistent
Codex threads from legacy ephemeral ones. Applied migrations are immutable;
subsequent schema changes must use a new versioned migration.

## Other languages

- [Česká dokumentace](README_cs.md)
