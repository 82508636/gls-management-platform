CREATE TABLE supplier_documents (
 id UUID PRIMARY KEY, supplier_id UUID NOT NULL REFERENCES suppliers(id), designation VARCHAR(200) NOT NULL,
 category VARCHAR(30) NOT NULL CHECK(category='CONTRACT'), reference VARCHAR(200) NOT NULL DEFAULT '',
 filename VARCHAR(255) NOT NULL, content BYTEA NOT NULL DEFAULT ''::bytea,
 expected_size INTEGER NOT NULL CHECK(expected_size BETWEEN 1 AND 10485760),
 completed BOOLEAN NOT NULL DEFAULT FALSE, created_at TIMESTAMPTZ NOT NULL DEFAULT now(), created_by VARCHAR(255) NOT NULL
);
CREATE INDEX supplier_documents_supplier_idx ON supplier_documents(supplier_id,completed);
