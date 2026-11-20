CREATE TABLE pickup_tasks (
    shipment_id UUID PRIMARY KEY REFERENCES shipments(id),
    driver_id UUID,
    driver_name VARCHAR(200),
    status VARCHAR(20) NOT NULL CHECK (status IN ('ASSIGNED','COMPLETED','DELETED')),
    version BIGINT NOT NULL DEFAULT 1,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by VARCHAR(200) NOT NULL,
    CHECK (status <> 'ASSIGNED' OR (driver_id IS NOT NULL AND driver_name IS NOT NULL))
);
