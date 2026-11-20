-- Preserve public customer codes and recipient links; only new allocations use the unified counter.
LOCK TABLE customers, recipients, customer_code_counters IN ACCESS EXCLUSIVE MODE;
ALTER TABLE customers DROP CONSTRAINT chk_customers_code_agency;
ALTER TABLE customers DROP CONSTRAINT chk_customers_agency;
ALTER TABLE customer_code_counters DROP CONSTRAINT customer_code_counters_next_number_check;
ALTER TABLE customer_code_counters ADD CONSTRAINT customer_code_counters_next_number_check
    CHECK (next_number BETWEEN 1 AND 1000000);

INSERT INTO customer_code_counters (agency, next_number)
SELECT 'LTFT', GREATEST(
    COALESCE((SELECT MAX(customer_code::INTEGER)+1 FROM customers WHERE customer_code ~ '^[0-9]{6}$'),1),
    COALESCE((SELECT MAX(code::INTEGER)+1 FROM recipients WHERE code ~ '^[0-9]{6}$'),1),
    COALESCE((SELECT MAX(CASE agency WHEN 'LTFT01' THEN 100000 WHEN 'LTFT02' THEN 200000 END + next_number)
              FROM customer_code_counters WHERE next_number>1 AND agency IN ('LTFT01','LTFT02')),1)
);
UPDATE customers SET agency='LTFT', updated_at=CURRENT_TIMESTAMP WHERE agency IN ('LTFT01','LTFT02');
DELETE FROM customer_code_counters WHERE agency IN ('LTFT01','LTFT02');
ALTER TABLE customers ADD CONSTRAINT chk_customers_agency CHECK (agency='LTFT');
ALTER TABLE customer_code_counters ADD CONSTRAINT chk_customer_counter_agency CHECK (agency='LTFT');
