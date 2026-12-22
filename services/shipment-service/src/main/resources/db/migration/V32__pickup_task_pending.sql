ALTER TABLE pickup_tasks DROP CONSTRAINT pickup_tasks_status_check;
ALTER TABLE pickup_tasks ADD CONSTRAINT pickup_tasks_status_check
    CHECK (status IN ('PENDING','ASSIGNED','COMPLETED','DELETED'));
