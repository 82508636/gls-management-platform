-- Independent integration records. No submission worker is installed in this version.
CREATE TABLE carrier_operations (
    id uuid PRIMARY KEY,
    shipment_id uuid NOT NULL,
    carrier_code varchar(40) NOT NULL,
    operation_type varchar(30) NOT NULL,
    external_reference varchar(100) NOT NULL,
    state varchar(30) NOT NULL CHECK (state IN ('DRAFT', 'PENDING', 'SUBMITTED', 'CONFIRMED', 'REJECTED', 'UNKNOWN')),
    carrier_shipment_uid varchar(100),
    carrier_shipment_number varchar(100),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT carrier_operations_reference_unique UNIQUE (carrier_code, external_reference),
    CONSTRAINT carrier_operations_business_unique UNIQUE (carrier_code, operation_type, shipment_id)
);

CREATE INDEX carrier_operations_state_idx ON carrier_operations (state, updated_at);
