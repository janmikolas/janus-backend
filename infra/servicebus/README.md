# Local execution transport

This directory contains the declarative configuration for the local Azure
Service Bus Emulator. It creates one namespace (`sbemulatorns`) and one queue
(`agent-run-requested`). The emulator and its SQL Server dependency are local
development services only; they are not a cloud deployment and must not be
used as production infrastructure.

PostgreSQL remains Janus's source of truth. The queue transports only durable
Agent Run identifiers written through the transactional outbox. It must not be
used as chat history, as a token-stream transport, or as the only record of an
execution result. Consumers must remain idempotent because message delivery is
at least once.

The queue requires Service Bus sessions. Every dispatch uses
`SessionId=chat:<chat UUID>:agent:<agent UUID>`, so runs for the same Agent in
the same Chat are consumed one at a time and in queue order. The session
processor accepts multiple sessions concurrently, which keeps unrelated Chats
and Agents parallel. Changing `RequiresSession` or the `SessionId` format on
only one side makes messages unusable; keep the emulator entity and producer
configuration coordinated.

Transient transport failures that are explicitly detected before Janus sends
`turn/start` can create a new, linked Agent Run automatically. PostgreSQL
schedules at most three such attempts through the same outbox with delays of
2, 4, and 8 seconds; the publisher reads only rows whose `available_at` is due.
The queue still carries only the durable run ID, and the existing Service Bus
session keeps each delayed retry serialized with other runs for the same Chat
and Agent. Failures after `turn/start`, MCP authentication/configuration
failures, and runs with partial output are never retried automatically.

## First-time setup

Create the local environment file and explicitly accept the Service Bus
Emulator and SQL Server Linux license terms after reviewing them:

```sh
cp .env.example .env
```

Set `JANUS_SERVICEBUS_ACCEPT_EULA=Y` in `.env`. Keep the checked-in `N` value
until the terms have actually been accepted. The SQL password in the template
is development-only and must be replaced for any shared environment.

Start the safe host helper from the backend directory. It requires `codex`,
`openssl`, and `jq`, creates an ignored capability-token file and a dedicated
empty workspace at `/tmp/janus-codex`, then starts the host-side Codex
app-server:

```sh
./infra/codex/start-app-server.sh
```

Copy the two absolute values printed by the helper to `.env`. Uncomment
`JANUS_CODEX_TOKEN_FILE` and set `JANUS_CODEX_WORKSPACE_PATH` to the printed
workspace path. Compose bind-mounts only the token file into the backend at
`/run/secrets/janus-codex-capability-token` in read-only mode. The workspace
path is sent to app-server as `thread/start.cwd` or `thread/resume.cwd`; it is
not a Docker path.

Before executing the equivalent command below, the helper reads
`codex mcp list --json` and adds one
`-c 'mcp_servers.<configured-name>.enabled=false'` override for every MCP
server that is actually configured on the host. For a host with only the
Janus-supported servers, the resulting command is equivalent to:

```sh
codex app-server \
  --listen ws://0.0.0.0:4500 \
  --ws-auth capability-token \
  --ws-token-file /absolute/path/to/codex-capability-token \
  -c 'model="gpt-5.6-luna"' \
  -c 'mcp_servers.kosik.enabled=false' \
  -c 'mcp_servers.rohlik.enabled=false' \
  -c 'apps._default.enabled=false'
```

The non-loopback listener is required so the backend container can reach the
host through `host.docker.internal`. Capability-token authentication is
mandatory. Keep TCP port 4500 blocked from public networks; Compose does not
publish or proxy it. The generated process overrides are a fail-closed
baseline: every MCP server configured on the host and all Codex Apps are
disabled before Janus starts a run. The helper does not create overrides for
server names absent from the Codex configuration because an `enabled` flag
without a `command` or `url` is not a valid MCP transport. An empty
`mcp_servers={}` override is not equivalent because Codex merges configuration
layers and would retain globally configured servers. Configured MCP names must
contain only letters, numbers, `_`, or `-`; the helper fails closed instead of
passing an ambiguous dotted override for any other name. The backend starts
Codex threads with the dedicated workspace and a read-only sandbox; it must not
send the host source repository as `cwd`.
The first run for one `(Chat, Agent)` pair uses `thread/start` with
`ephemeral=false`; later terminal runs in that pair use `thread/resume` with
the persisted thread ID. Legacy ephemeral thread IDs are deliberately not
resumed after this behavior is deployed.

`JANUS_CODEX_MCP_ENABLED=true` enables only Janus's per-Agent-Run MCP
allow-list. It does not globally enable MCP. For example, a Košík-only Agent
Run sends this `thread/start.params.config` or `thread/resume.params.config`
value:

```json
{
  "mcp_servers": {
    "kosik": { "enabled": true, "required": true },
    "rohlik": { "enabled": false }
  },
  "apps": {
    "_default": { "enabled": false }
  }
}
```

A Rohlík-only run reverses the `kosik` and `rohlik` booleans. An Agent that is
explicitly configured with both connectors enables and requires both. Setting
`required=true` on each selected server makes `thread/start` and
`thread/resume` fail closed if that server cannot initialize or its OAuth
credentials are unavailable.
Unselected servers stay disabled and do not need `required`.

The server IDs are case-sensitive and can be checked without displaying
tokens:

```sh
codex mcp list
```

Authenticate each selected server on the host before starting customer runs.
If app-server reports `notLoggedIn`, `invalid_token`, or
`reauthenticationRequired`, an operator must reconnect that server with
`codex mcp login kosik` or `codex mcp login rohlik`; Janus must not start login,
clear credentials, or silently fall back to a different server. A per-run
allow-list takes effect on each thread start or resume and does not require
restarting the host app-server. Restart it only after changing the process-level
baseline.

Start the stack normally:

```sh
docker compose up --build
```

Compose waits for SQL Server, starts the emulator, and uses its official
`/health` endpoint before it starts the backend. The AMQP and health ports are
bound only to host loopback. You can inspect readiness with:

```sh
curl --fail http://127.0.0.1:5300/health
```

The backend receives these local-only settings:

- `JANUS_SERVICE_BUS_CONNECTION_STRING` points to
  `janus-servicebus-emulator` on the Compose network;
- `JANUS_SERVICE_BUS_QUEUE_NAME=agent-run-requested`;
- `JANUS_CODEX_APP_SERVER_URL=ws://host.docker.internal:4500`;
- `JANUS_CODEX_CAPABILITY_TOKEN_FILE` points to the read-only mounted file;
- `JANUS_CODEX_MODEL=gpt-5.6-luna` and `JANUS_CODEX_MCP_ENABLED=true`;
- `JANUS_CODEX_WORKSPACE_PATH=/tmp/janus-codex` identifies the isolated host
  directory used as the thread start/resume `cwd`.

The emulator recreates its entities from `Config.json` when it starts. Changes
to that file require an emulator restart. `docker compose down` preserves the
named SQL volume; never use `docker compose down --volumes` unless deleting all
local state is intentional.

References:

- [Test locally by using the Azure Service Bus Emulator](https://learn.microsoft.com/azure/service-bus-messaging/test-locally-with-service-bus-emulator)
- [Codex app-server](https://developers.openai.com/codex/app-server)
