CREATE TABLE collaborator_accounts (
    collaborator_id UUID PRIMARY KEY,
    version BIGINT NOT NULL,
    user_id VARCHAR(255) UNIQUE,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
