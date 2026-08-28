ALTER TABLE agent_run
    ADD COLUMN retry_of_agent_run_id BIGINT;

ALTER TABLE agent_run
    ADD CONSTRAINT fk_agent_run_retry_source
        FOREIGN KEY (retry_of_agent_run_id) REFERENCES agent_run (id),
    ADD CONSTRAINT ck_agent_run_retry_not_self
        CHECK (retry_of_agent_run_id IS NULL OR retry_of_agent_run_id <> id);

CREATE INDEX ix_agent_run_retry_of_agent_run_id
    ON agent_run (retry_of_agent_run_id)
    WHERE retry_of_agent_run_id IS NOT NULL;
