CREATE TABLE additional_fees (
    id UUID PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE CHECK (code = upper(code)),
    display_order INTEGER NOT NULL DEFAULT 0 CHECK (display_order >= 0),
    configuration JSONB NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by VARCHAR(120) NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by VARCHAR(120) NOT NULL
);
CREATE INDEX additional_fees_order_idx ON additional_fees(display_order, code);
