ALTER TABLE shipments DROP CONSTRAINT shipments_status;
ALTER TABLE shipments ADD CONSTRAINT shipments_status
    CHECK (shipment_status IN ('CREATED', 'IN_TRANSIT', 'DELIVERED', 'CANCELLED', 'INCIDENT'));
