CREATE TABLE customer_pricing_plans (
    customer_id UUID PRIMARY KEY,
    plan_id UUID REFERENCES pricing_plans(id),
    revision BIGINT NOT NULL DEFAULT 1,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by VARCHAR(120) NOT NULL
);
