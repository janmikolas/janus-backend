ALTER TABLE agent_run
    ADD COLUMN provider_thread_resumable BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_agent_run_resumable_provider_thread CHECK (
        provider_thread_resumable = FALSE OR provider_thread_id IS NOT NULL
    );

CREATE INDEX ix_agent_run_resumable_context
    ON agent_run (owner_user_id, agent_uuid, id DESC)
    WHERE provider_thread_resumable = TRUE;
