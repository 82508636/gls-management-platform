CREATE TABLE notification_outbox (
    id UUID PRIMARY KEY,
    shipment_id UUID NOT NULL REFERENCES shipments(id),
    payload TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    UNIQUE (shipment_id)
);

CREATE INDEX notification_outbox_pending_idx ON notification_outbox(created_at) WHERE published_at IS NULL;
