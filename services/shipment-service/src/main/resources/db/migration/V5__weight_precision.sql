-- Preserve quoted weights without an implicit three-decimal billing increment.
ALTER TABLE shipments
    ALTER COLUMN actual_weight_kg TYPE numeric,
    ALTER COLUMN volumetric_weight_kg TYPE numeric,
    ALTER COLUMN chargeable_weight_kg TYPE numeric,
    ALTER COLUMN length_cm TYPE numeric,
    ALTER COLUMN width_cm TYPE numeric,
    ALTER COLUMN height_cm TYPE numeric,
    ADD COLUMN weight_pieces jsonb;
