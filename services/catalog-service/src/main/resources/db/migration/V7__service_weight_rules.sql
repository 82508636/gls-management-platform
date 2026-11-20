ALTER TABLE operational_services
    ADD COLUMN volumetric_divisor numeric(15,6) CHECK (volumetric_divisor > 0),
    ADD COLUMN weight_rounding_step_kg numeric(13,6) CHECK (weight_rounding_step_kg > 0);
