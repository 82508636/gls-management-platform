-- Durable at-most-once reservations; business payloads are never stored here.
CREATE TABLE request_operations (
    owner_id VARCHAR(64) NOT NULL,
    operation_key VARCHAR(100) NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    permissions VARCHAR(64) NOT NULL,
    state VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    response_status INTEGER,
    content_type VARCHAR(200),
    location TEXT,
    response_body BYTEA,
    PRIMARY KEY (owner_id, operation_key)
);
CREATE INDEX request_operations_retention ON request_operations (created_at) WHERE state = 'COMPLETE';
