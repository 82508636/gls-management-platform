ALTER TABLE collaborators DROP CONSTRAINT collaborators_agency_check;
UPDATE collaborators SET agency='LTFT', updated_at=CURRENT_TIMESTAMP,
    updated_by='migration:unify-ltft' WHERE agency IN ('LTFT01','LTFT02');
ALTER TABLE collaborators ADD CONSTRAINT collaborators_agency_check CHECK (agency='LTFT');
