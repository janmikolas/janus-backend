ALTER TABLE agent_run
    DROP CONSTRAINT ck_agent_run_tool_policy,
    ADD CONSTRAINT ck_agent_run_tool_policy
        CHECK (tool_policy IN ('DISABLED', 'MCP_ALLOWLIST'));

CREATE TABLE agent_run_connector_snapshot (
    agent_run_id BIGINT NOT NULL,
    connector_code VARCHAR(32) NOT NULL,
    CONSTRAINT pk_agent_run_connector_snapshot PRIMARY KEY (agent_run_id, connector_code),
    CONSTRAINT fk_agent_run_connector_snapshot_run
        FOREIGN KEY (agent_run_id) REFERENCES agent_run (id) ON DELETE CASCADE,
    CONSTRAINT ck_agent_run_connector_snapshot_code CHECK (connector_code IN ('KOSIK', 'ROHLIK'))
);
