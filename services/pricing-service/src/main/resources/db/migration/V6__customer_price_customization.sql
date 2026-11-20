ALTER TABLE pricing_plans ADD COLUMN owner_customer_id UUID;
ALTER TABLE pricing_plans ADD COLUMN source_plan_id UUID REFERENCES pricing_plans(id);

CREATE TABLE customer_price_audit (
 id BIGSERIAL PRIMARY KEY,
 plan_id UUID NOT NULL,
 group_id VARCHAR(40),
 actor VARCHAR(120) NOT NULL,
 changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 before_data JSONB,
 after_data JSONB NOT NULL
);
CREATE FUNCTION audit_customer_prices() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS (SELECT 1 FROM pricing_plans WHERE id=NEW.plan_id AND owner_customer_id IS NOT NULL) THEN
  INSERT INTO customer_price_audit(plan_id,group_id,actor,before_data,after_data)
  VALUES(NEW.plan_id,NEW.group_id,NEW.updated_by,CASE WHEN TG_OP='UPDATE' THEN OLD.data ELSE NULL END,NEW.data);
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER customer_price_changes AFTER INSERT OR UPDATE ON service_price_groups
FOR EACH ROW EXECUTE FUNCTION audit_customer_prices();

CREATE FUNCTION enforce_customer_price_owner() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF EXISTS(SELECT 1 FROM pricing_plans WHERE id=NEW.plan_id AND owner_customer_id IS NOT NULL AND owner_customer_id<>NEW.customer_id) THEN
  RAISE EXCEPTION 'A personalized table belongs to another customer' USING ERRCODE='23514';
 END IF;
 RETURN NEW;
END $$;
CREATE TRIGGER customer_price_owner BEFORE INSERT OR UPDATE ON customer_pricing_plans
FOR EACH ROW EXECUTE FUNCTION enforce_customer_price_owner();
