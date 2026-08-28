ALTER TABLE agent_run
    ADD COLUMN retry_kind VARCHAR(16),
    ADD COLUMN automatic_retry_attempt SMALLINT NOT NULL DEFAULT 0;

UPDATE agent_run
SET retry_kind = 'MANUAL'
WHERE retry_of_agent_run_id IS NOT NULL;

ALTER TABLE agent_run
    ADD CONSTRAINT ck_agent_run_retry_metadata CHECK (
        (retry_of_agent_run_id IS NULL
            AND retry_kind IS NULL
            AND automatic_retry_attempt = 0)
        OR (retry_of_agent_run_id IS NOT NULL
            AND retry_kind = 'MANUAL'
            AND automatic_retry_attempt = 0)
        OR (retry_of_agent_run_id IS NOT NULL
            AND retry_kind = 'AUTOMATIC'
            AND automatic_retry_attempt BETWEEN 1 AND 3)
    );

CREATE UNIQUE INDEX uq_agent_run_automatic_retry_parent
    ON agent_run (retry_of_agent_run_id)
    WHERE retry_kind = 'AUTOMATIC';

ALTER TABLE agent_run_outbox
    ADD COLUMN available_at TIMESTAMPTZ;

UPDATE agent_run_outbox
SET available_at = created_at;

ALTER TABLE agent_run_outbox
    ALTER COLUMN available_at SET NOT NULL;

CREATE INDEX ix_agent_run_outbox_due
    ON agent_run_outbox (available_at, id)
    WHERE published_at IS NULL;
