-- Independent reference data; an import never rewrites existing commercial zones.
-- No code becomes authoritative merely because this table exists.
CREATE TABLE postal_code_reference (
    country VARCHAR(2) NOT NULL CHECK (country IN ('PT','ES')),
    postal_code VARCHAR(8) NOT NULL,
    region VARCHAR(24) NOT NULL CHECK (region IN ('CONTINENTAL','ISLANDS','EXTRAMARITIME')),
    source VARCHAR(80) NOT NULL,
    imported_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (country, postal_code),
    CHECK ((country='PT' AND postal_code ~ '^[0-9]{4}-[0-9]{3}$' AND region IN ('CONTINENTAL','ISLANDS'))
        OR (country='ES' AND postal_code ~ '^[0-9]{5}$' AND region IN ('CONTINENTAL','EXTRAMARITIME')))
);
CREATE INDEX postal_code_reference_region_idx ON postal_code_reference(country,region,postal_code);
