-- Replace the untouched V14 templates with actual imported codes. Zone IDs,
-- service associations, prices and active status are deliberately retained.
ALTER TABLE billing_zones ADD COLUMN reference_region VARCHAR(24);
ALTER TABLE billing_zones ADD CONSTRAINT billing_zone_reference_region_check CHECK (
    reference_region IS NULL OR
    (reference_country='PT' AND reference_region IN ('CONTINENTAL','ISLANDS')) OR
    (reference_country='ES' AND reference_region IN ('CONTINENTAL','EXTRAMARITIME'))
);

WITH targets(id, country, region) AS (VALUES
 ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1401'::uuid,'PT','CONTINENTAL'),
 ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1402'::uuid,'PT','ISLANDS'),
 ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1403'::uuid,'ES','CONTINENTAL'),
 ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1404'::uuid,'ES','EXTRAMARITIME')
)
UPDATE billing_zones z SET reference_country=t.country, reference_region=t.region
FROM targets t
WHERE z.id=t.id AND z.country=t.country AND z.created_by='migration:V14'
  AND z.updated_by='migration:V14' AND z.version=0 AND z.reference_country IS NULL
  AND EXISTS (SELECT 1 FROM postal_code_reference r WHERE r.country=t.country AND r.region=t.region);

DELETE FROM billing_zone_postal_codes p USING billing_zones z
WHERE p.billing_zone_id=z.id AND z.reference_region IS NOT NULL
  AND z.id IN ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1401'::uuid,'a77931d0-c83b-4f0b-a47c-7cd8bc3f1402'::uuid,
               'a77931d0-c83b-4f0b-a47c-7cd8bc3f1403'::uuid,'a77931d0-c83b-4f0b-a47c-7cd8bc3f1404'::uuid);
