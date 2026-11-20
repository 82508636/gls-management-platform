-- Initial postal-format templates, not an authoritative directory of assigned
-- postcodes. These zones are intentionally not linked to services or tariffs.
-- Never modify an existing zone when a code, designation or UUID already exists.
WITH defaults(id, code, designation, country) AS (VALUES
 ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1401'::uuid,'PT_CONTINENTAL','Portugal Continental','PT'),
 ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1402'::uuid,'PT_ILHAS','Portugal Ilhas','PT'),
 ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1403'::uuid,'ES_CONTINENTAL','Espanha Continental','ES'),
 ('a77931d0-c83b-4f0b-a47c-7cd8bc3f1404'::uuid,'ES_EXTRAMARITIMO','Espanha Extramarítimo','ES')
)
INSERT INTO billing_zones(id,code,designation,zone_type,country,group_name,active,created_at,created_by,updated_at,updated_by)
SELECT d.id,d.code,d.designation,'DESTINATION_POSTAL_CODES',d.country,NULL,true,CURRENT_TIMESTAMP,'migration:V14',CURRENT_TIMESTAMP,'migration:V14'
FROM defaults d
WHERE NOT EXISTS (SELECT 1 FROM billing_zones z WHERE lower(z.code)=lower(d.code) OR lower(z.designation)=lower(d.designation))
ON CONFLICT DO NOTHING;

WITH patterns(id, pattern) AS (
 SELECT 'a77931d0-c83b-4f0b-a47c-7cd8bc3f1401'::uuid, n::text || '######' FROM generate_series(1,8) n
 UNION ALL SELECT 'a77931d0-c83b-4f0b-a47c-7cd8bc3f1402'::uuid, '9######'
 UNION ALL SELECT 'a77931d0-c83b-4f0b-a47c-7cd8bc3f1403'::uuid, lpad(n::text,2,'0') || '###' FROM generate_series(1,50) n WHERE n NOT IN (7,35,38)
 UNION ALL SELECT 'a77931d0-c83b-4f0b-a47c-7cd8bc3f1404'::uuid, n || '###' FROM unnest(ARRAY['07','35','38','51','52']) n
)
INSERT INTO billing_zone_postal_codes(billing_zone_id,postal_code_pattern)
SELECT p.id,p.pattern FROM patterns p JOIN billing_zones z ON z.id=p.id
WHERE z.created_by='migration:V14' AND z.updated_by='migration:V14' AND z.version=0
ON CONFLICT DO NOTHING;
