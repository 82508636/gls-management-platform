CREATE TABLE supplier_categories (
    id UUID PRIMARY KEY, designation VARCHAR(100) NOT NULL, active BOOLEAN NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL, created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL, updated_by VARCHAR(255) NOT NULL
);
CREATE UNIQUE INDEX supplier_category_name_unique ON supplier_categories (lower(btrim(designation)));
CREATE SEQUENCE supplier_code_seq START WITH 1;
CREATE TABLE suppliers (
    id UUID PRIMARY KEY, code BIGINT NOT NULL UNIQUE,
    category_id UUID NOT NULL REFERENCES supplier_categories(id),
    vat_country VARCHAR(2) NOT NULL, vat_number VARCHAR(32), data JSONB NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL, created_by VARCHAR(255) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL, updated_by VARCHAR(255) NOT NULL,
    UNIQUE(vat_country, vat_number)
);
CREATE INDEX supplier_category_idx ON suppliers(category_id);
