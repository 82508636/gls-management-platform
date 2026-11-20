ALTER TABLE shipments ADD COLUMN revision bigint NOT NULL DEFAULT 0;
ALTER TABLE shipments ADD COLUMN edit_request jsonb;
CREATE TABLE shipment_history (
    id uuid PRIMARY KEY,
    shipment_id uuid NOT NULL REFERENCES shipments(id),
    revision bigint NOT NULL,
    changed_at timestamptz NOT NULL,
    changed_by varchar(120) NOT NULL,
    before_data jsonb NOT NULL,
    after_data jsonb NOT NULL,
    UNIQUE (shipment_id, revision)
);
