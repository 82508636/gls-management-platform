CREATE SEQUENCE collection_request_number_seq START WITH 1;
CREATE TABLE collection_requests (
    id UUID PRIMARY KEY,
    number VARCHAR(40) NOT NULL UNIQUE,
    customer_name VARCHAR(200) NOT NULL,
    requested_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('REQUESTED','SCHEDULED','COLLECTED','CANCELLED')),
    data JSONB NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL,
    created_by VARCHAR(120) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by VARCHAR(120) NOT NULL
);
CREATE INDEX collection_requests_date_idx ON collection_requests(requested_date DESC,id);
CREATE INDEX collection_requests_status_date_idx ON collection_requests(status,requested_date DESC);
