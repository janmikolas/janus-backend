ALTER TABLE agent
    ADD CONSTRAINT ck_agent_instructions_not_blank
        CHECK (char_length(btrim(instructions)) > 0);
