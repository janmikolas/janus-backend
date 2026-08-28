CREATE TABLE user_accounts (
    id UUID PRIMARY KEY,
    email VARCHAR(320) NOT NULL,
    normalized_email VARCHAR(320) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    roles VARCHAR(255) NOT NULL DEFAULT 'user',
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_user_accounts_normalized_email UNIQUE (normalized_email)
);
