CREATE TABLE service_price_groups (
 plan_id UUID NOT NULL REFERENCES pricing_plans(id) ON DELETE CASCADE,
 group_id VARCHAR(40) NOT NULL,
 revision BIGINT NOT NULL DEFAULT 1,
 data JSONB NOT NULL,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_by VARCHAR(120) NOT NULL,
 PRIMARY KEY(plan_id,group_id)
);
