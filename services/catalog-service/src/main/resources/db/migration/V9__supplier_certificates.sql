CREATE TABLE supplier_certificates (
 id UUID PRIMARY KEY, supplier_id UUID NOT NULL REFERENCES suppliers(id),
 certificate_type VARCHAR(200) NOT NULL, reference VARCHAR(200) NOT NULL DEFAULT '',
 issued_on DATE, expires_on DATE, warning_days INTEGER NOT NULL DEFAULT 30 CHECK(warning_days BETWEEN 0 AND 3650),
 notes VARCHAR(2000) NOT NULL DEFAULT '', document_name VARCHAR(255), document_type VARCHAR(50), document_content BYTEA,
 version BIGINT NOT NULL DEFAULT 0, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), created_by VARCHAR(255) NOT NULL,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(), updated_by VARCHAR(255) NOT NULL,
 CHECK (issued_on IS NULL OR expires_on IS NULL OR issued_on <= expires_on)
);
CREATE INDEX supplier_certificates_supplier_idx ON supplier_certificates(supplier_id);
CREATE TABLE supplier_certificate_history (
 id UUID PRIMARY KEY, certificate_id UUID NOT NULL REFERENCES supplier_certificates(id),
 version BIGINT NOT NULL, action VARCHAR(20) NOT NULL, changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 changed_by VARCHAR(255) NOT NULL, details JSONB NOT NULL
);
