#!/usr/bin/env sh

set -eu

script_directory=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
backend_directory=$(CDPATH= cd -- "$script_directory/../.." && pwd)

codex_token_file=${JANUS_CODEX_TOKEN_FILE:-$backend_directory/.secrets/codex-capability-token}
codex_workspace_path=${JANUS_CODEX_WORKSPACE_PATH:-/tmp/janus-codex}
codex_model=${JANUS_CODEX_MODEL:-gpt-5.6-luna}
codex_port=${JANUS_CODEX_APP_SERVER_PORT:-4500}

if ! command -v codex >/dev/null 2>&1; then
    echo "codex is not available on PATH" >&2
    exit 1
fi

if ! command -v openssl >/dev/null 2>&1; then
    echo "openssl is required to generate the capability token" >&2
    exit 1
fi

if ! command -v jq >/dev/null 2>&1; then
    echo "jq is required to build the fail-closed MCP configuration" >&2
    exit 1
fi

umask 077
mkdir -p "$(dirname -- "$codex_token_file")" "$codex_workspace_path"

if [ ! -f "$codex_token_file" ]; then
    openssl rand -hex 32 > "$codex_token_file"
fi

chmod 600 "$codex_token_file"
chmod 700 "$codex_workspace_path"

echo "Codex capability token: $codex_token_file"
echo "Codex isolated workspace: $codex_workspace_path"
echo "Set these values in backend/.env before starting Compose:"
echo "JANUS_CODEX_TOKEN_FILE=$codex_token_file"
echo "JANUS_CODEX_WORKSPACE_PATH=$codex_workspace_path"
echo "JANUS_CODEX_MCP_ENABLED=true"

codex_mcp_overrides=$(
    codex mcp list --json |
        jq -r '
            if type != "array" or
                any(.[]; (.name | type) != "string" or (.name | test("^[A-Za-z0-9_-]+$") | not))
            then
                error("codex mcp list returned an unexpected response")
            else
                map("mcp_servers." + .name + ".enabled=false") | join("\n")
            end
        '
)

set -- codex app-server \
    --listen "ws://0.0.0.0:$codex_port" \
    --ws-auth capability-token \
    --ws-token-file "$codex_token_file" \
    -c "model=\"$codex_model\""

while IFS= read -r codex_mcp_override; do
    if [ -n "$codex_mcp_override" ]; then
        set -- "$@" -c "$codex_mcp_override"
    fi
done <<EOF
$codex_mcp_overrides
EOF

set -- "$@" -c 'apps._default.enabled=false'

exec "$@"
