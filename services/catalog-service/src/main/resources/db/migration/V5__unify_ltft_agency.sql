-- Preserve restrictions (fail closed). Either old agency blocked means LTFT is blocked.
ALTER TABLE operational_service_blocked_agencies DROP CONSTRAINT operational_service_agency;
UPDATE operational_services SET version=version+1, updated_at=CURRENT_TIMESTAMP,
    updated_by='migration:unify-ltft'
WHERE id IN (SELECT service_id FROM operational_service_blocked_agencies WHERE agency IN ('LTFT01','LTFT02'));
INSERT INTO operational_service_blocked_agencies(service_id,agency)
SELECT DISTINCT service_id,'LTFT' FROM operational_service_blocked_agencies
WHERE agency IN ('LTFT01','LTFT02') ON CONFLICT DO NOTHING;
DELETE FROM operational_service_blocked_agencies WHERE agency IN ('LTFT01','LTFT02');
ALTER TABLE operational_service_blocked_agencies ADD CONSTRAINT operational_service_agency CHECK (agency='LTFT');

-- Change only agency properties, never supplier names, addresses, IDs or pricing references.
UPDATE suppliers SET data=jsonb_set(jsonb_set(data,'{billingAgency}',
    to_jsonb(CASE WHEN data->>'billingAgency' IN ('LTFT01','LTFT02') THEN 'LTFT' ELSE data->>'billingAgency' END)),
    '{authorizedAgencies}', (SELECT jsonb_agg(DISTINCT CASE WHEN agency IN ('LTFT01','LTFT02') THEN 'LTFT' ELSE agency END)
                            FROM jsonb_array_elements_text(data->'authorizedAgencies') AS agencies(agency))),
    version=version+1,updated_at=CURRENT_TIMESTAMP,updated_by='migration:unify-ltft'
WHERE data->>'billingAgency' IN ('LTFT01','LTFT02') OR data->'authorizedAgencies' ?| ARRAY['LTFT01','LTFT02'];
ALTER TABLE suppliers ADD CONSTRAINT suppliers_ltft_agencies CHECK (
    data @> '{"billingAgency":"LTFT","authorizedAgencies":["LTFT"]}'::jsonb
    AND data->'authorizedAgencies'='["LTFT"]'::jsonb);
