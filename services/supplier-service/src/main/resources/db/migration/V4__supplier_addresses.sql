CREATE TABLE supplier_addresses (
    id UUID PRIMARY KEY,
    supplier_id UUID NOT NULL REFERENCES suppliers(id),
    designation VARCHAR(200) NOT NULL,
    address_type VARCHAR(20) NOT NULL CHECK (address_type IN ('BILLING','OPERATION','OTHER')),
    street VARCHAR(300) NOT NULL,
    postal_code VARCHAR(20) NOT NULL,
    locality VARCHAR(120) NOT NULL,
    country VARCHAR(2) NOT NULL,
    contact_name VARCHAR(200) NOT NULL DEFAULT '',
    phone VARCHAR(30) NOT NULL DEFAULT '',
    email VARCHAR(200) NOT NULL DEFAULT '',
    is_primary BOOLEAN NOT NULL DEFAULT FALSE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by VARCHAR(255) NOT NULL
);
CREATE INDEX supplier_addresses_supplier_idx ON supplier_addresses(supplier_id);
