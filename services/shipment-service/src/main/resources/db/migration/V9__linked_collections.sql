ALTER TABLE collection_requests ADD COLUMN shipment_id UUID UNIQUE REFERENCES shipments(id);
ALTER TABLE collection_requests DROP CONSTRAINT collection_requests_status_check;
ALTER TABLE collection_requests ADD CONSTRAINT collection_requests_status_check
    CHECK (status IN ('REQUESTED','SCHEDULED','IN_COLLECTION','COLLECTED','CANCELLED'));
-- Existing independent requests are retained; all new requests require a shipment in the application.
