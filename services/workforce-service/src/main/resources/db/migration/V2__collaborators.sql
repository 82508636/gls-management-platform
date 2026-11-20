CREATE SEQUENCE collaborator_code_seq START WITH 1;
CREATE TABLE collaborators (
    id UUID PRIMARY KEY, code VARCHAR(32) NOT NULL UNIQUE,
    full_name VARCHAR(200) NOT NULL,
    account_profile_id VARCHAR(40) NOT NULL REFERENCES account_profiles(id),
    professional_category_id VARCHAR(40) REFERENCES professional_categories(id),
    agency VARCHAR(10) NOT NULL CHECK (agency IN ('LTFT01','LTFT02')),
    active BOOLEAN NOT NULL, details JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL, created_by VARCHAR(200) NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL, updated_by VARCHAR(200) NOT NULL
);
CREATE INDEX collaborators_name_idx ON collaborators(lower(full_name));
CREATE INDEX collaborators_active_idx ON collaborators(active);
