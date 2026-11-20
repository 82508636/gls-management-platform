-- Reference zones do not establish carrier coverage and are never linked to services here.
ALTER TABLE billing_zones ADD COLUMN reference_country VARCHAR(2);
ALTER TABLE billing_zones ADD CONSTRAINT billing_zone_reference_country_check
    CHECK (reference_country IS NULL OR reference_country = country);
CREATE INDEX european_postal_reference_normalized_idx ON european_postal_reference
    (country, (regexp_replace(postal_code, '[ -]', '', 'g')));

WITH countries(country, designation) AS (VALUES
 ('AL','Albânia'),('AT','Áustria'),('BE','Bélgica'),('BG','Bulgária'),('CH','Suíça'),
 ('CY','Chipre'),('CZ','Chéquia'),('DE','Alemanha'),('DK','Dinamarca'),('EE','Estónia'),
 ('FI','Finlândia'),('FO','Ilhas Faroé'),('FR','França'),('GB','Reino Unido'),('GR','Grécia'),
 ('HR','Croácia'),('HU','Hungria'),('IE','Irlanda'),('IT','Itália'),('LT','Lituânia'),
 ('LU','Luxemburgo'),('LV','Letónia'),('MK','Macedónia do Norte'),('MT','Malta'),
 ('NL','Países Baixos'),('NO','Noruega'),('PL','Polónia'),('RO','Roménia'),('RS','Sérvia'),
 ('SE','Suécia'),('SI','Eslovénia'),('SK','Eslováquia'),('TR','Turquia')
)
INSERT INTO billing_zones(id, code, designation, zone_type, country, group_name, active,
                          created_at, created_by, updated_at, updated_by, reference_country)
SELECT md5('ltft-postal-reference-zone-v17-' || c.country)::uuid, 'REF_' || c.country,
       c.designation || ' — referência postal', 'DESTINATION_POSTAL_CODES', c.country,
       'Cobertura GLS não confirmada', true, CURRENT_TIMESTAMP, 'migration:V17', CURRENT_TIMESTAMP,
       'migration:V17', c.country
FROM countries c
WHERE EXISTS (SELECT 1 FROM european_postal_reference r WHERE r.country=c.country)
  AND NOT EXISTS (SELECT 1 FROM billing_zones z WHERE lower(z.code)=lower('REF_' || c.country)
      OR lower(z.designation)=lower(c.designation || ' — referência postal'))
ON CONFLICT DO NOTHING;
