ALTER TABLE shipments ADD COLUMN price_breakdown jsonb;
-- Historical amounts and their original subtotal semantics are intentionally unchanged.
