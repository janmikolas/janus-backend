ALTER TABLE agent_run
    ADD COLUMN agent_uuid UUID,
    ADD COLUMN provider_thread_id VARCHAR(255),
    ADD COLUMN provider_turn_id VARCHAR(255);

UPDATE agent_run AS run
SET agent_uuid = agent.uuid
FROM agent
WHERE run.agent_id = agent.id
  AND run.owner_user_id = agent.owner_user_id;

ALTER TABLE agent_run
    ALTER COLUMN agent_uuid SET NOT NULL,
    ADD CONSTRAINT ck_agent_run_provider_ids CHECK (
        (provider_thread_id IS NULL AND provider_turn_id IS NULL)
        OR (char_length(btrim(provider_thread_id)) > 0 AND char_length(btrim(provider_turn_id)) > 0)
    ),
    ADD CONSTRAINT ck_agent_run_queued_without_provider_ids CHECK (
        status <> 'QUEUED'
        OR (provider_thread_id IS NULL AND provider_turn_id IS NULL)
    );

CREATE INDEX ix_agent_run_agent_uuid
    ON agent_run (agent_uuid);

ALTER TABLE agent_run_outbox
    ADD COLUMN agent_run_uuid UUID;

UPDATE agent_run_outbox AS outbox
SET agent_run_uuid = run.uuid
FROM agent_run AS run
WHERE outbox.agent_run_id = run.id
  AND outbox.owner_user_id = run.owner_user_id;

ALTER TABLE agent_run_outbox
    ALTER COLUMN agent_run_uuid SET NOT NULL;
