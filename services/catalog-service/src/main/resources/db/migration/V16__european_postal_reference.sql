-- Postal reference only: inclusion does not imply GLS service availability.
-- Kept separate from PT/ES reference and existing commercial billing zones.
CREATE TABLE european_postal_reference (
    country VARCHAR(2) NOT NULL CHECK (country ~ '^[A-Z]{2}$'),
    postal_code VARCHAR(24) NOT NULL CHECK (postal_code ~ '^[A-Z0-9][A-Z0-9 -]{0,23}$'),
    source VARCHAR(80) NOT NULL,
    source_url TEXT NOT NULL,
    imported_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    coverage_status VARCHAR(20) NOT NULL DEFAULT 'UNVERIFIED' CHECK (coverage_status = 'UNVERIFIED'),
    data_scope VARCHAR(24) NOT NULL DEFAULT 'PARTIAL_OR_UNKNOWN' CHECK (data_scope = 'PARTIAL_OR_UNKNOWN'),
    PRIMARY KEY (country, postal_code)
);
CREATE INDEX european_postal_reference_source_idx ON european_postal_reference(country,source,postal_code);
