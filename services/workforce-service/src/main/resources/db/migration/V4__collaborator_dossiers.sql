CREATE TABLE collaborator_dossiers (
    collaborator_id uuid PRIMARY KEY REFERENCES collaborators(id) ON DELETE CASCADE,
    version bigint NOT NULL DEFAULT 0,
    data jsonb NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    updated_by varchar(200) NOT NULL
);
CREATE TABLE collaborator_documents (
    id uuid PRIMARY KEY,
    collaborator_id uuid NOT NULL REFERENCES collaborators(id) ON DELETE CASCADE,
    title varchar(200) NOT NULL,
    kind varchar(30) NOT NULL CHECK (kind IN ('PAYSLIP','IDENTIFICATION','MEDICAL','OTHER')),
    media_type varchar(40) NOT NULL,
    content bytea NOT NULL CHECK (octet_length(content) BETWEEN 1 AND 1048576),
    created_at timestamptz NOT NULL DEFAULT now(),
    created_by varchar(200) NOT NULL
);
CREATE INDEX collaborator_documents_owner ON collaborator_documents(collaborator_id);
