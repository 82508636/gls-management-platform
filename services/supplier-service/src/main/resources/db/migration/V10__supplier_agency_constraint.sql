-- New supplier records use the same agency restriction as the existing catalogue.
ALTER TABLE suppliers ADD CONSTRAINT suppliers_ltft_agencies CHECK (
    data @> '{"billingAgency":"LTFT","authorizedAgencies":["LTFT"]}'::jsonb
    AND data->'authorizedAgencies'='["LTFT"]'::jsonb
);
