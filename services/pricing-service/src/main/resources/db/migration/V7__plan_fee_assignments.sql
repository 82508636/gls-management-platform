-- A tariff contains transport prices; a single external fee may be in force on a given day.
CREATE TABLE plan_fee_assignments (
    plan_id uuid PRIMARY KEY REFERENCES pricing_plans(id),
    fee_id uuid,
    valid_from date NOT NULL,
    valid_to date,
    revision bigint NOT NULL DEFAULT 1,
    updated_by varchar(120) NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CHECK (valid_to IS NULL OR valid_to >= valid_from)
);
CREATE TABLE plan_fee_audit (
    id bigserial PRIMARY KEY,
    plan_id uuid NOT NULL,
    before_data jsonb,
    after_data jsonb,
    actor varchar(120) NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT now()
);
