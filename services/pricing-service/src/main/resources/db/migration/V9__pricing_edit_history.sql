create table pricing_edit_history (
 id bigserial primary key, plan_id uuid not null, actor varchar(120) not null,
 changed_at timestamptz not null default now(), section varchar(80) not null,
 before_data jsonb, after_data jsonb not null
);
create index idx_pricing_edit_history_plan on pricing_edit_history(plan_id,id desc);
create function record_pricing_plan_edit() returns trigger language plpgsql as $$
declare before_value jsonb; after_value jsonb;
begin
 after_value := to_jsonb(NEW) - array['updated_at','updated_by','created_at','created_by','revision'];
 before_value := to_jsonb(OLD) - array['updated_at','updated_by','created_at','created_by','revision'];
 if before_value is distinct from after_value then
  insert into pricing_edit_history(plan_id,actor,section,before_data,after_data) values(NEW.id,NEW.updated_by,'Tabela',before_value,after_value);
 end if;
 return NEW;
end $$;
create function record_pricing_group_edit() returns trigger language plpgsql as $$
declare before_value jsonb;
begin
 if TG_OP='UPDATE' then before_value := OLD.data; end if;
 if before_value is distinct from NEW.data then
  insert into pricing_edit_history(plan_id,actor,section,before_data,after_data) values(NEW.plan_id,NEW.updated_by,'Serviços: '||NEW.group_id,before_value,NEW.data);
 end if;
 return NEW;
end $$;
create function record_pricing_fee_edit() returns trigger language plpgsql as $$
declare before_value jsonb; after_value jsonb;
begin
 after_value := to_jsonb(NEW) - array['updated_at','updated_by','revision'];
 if TG_OP='UPDATE' then before_value := to_jsonb(OLD) - array['updated_at','updated_by','revision']; end if;
 if before_value is distinct from after_value then
  insert into pricing_edit_history(plan_id,actor,section,before_data,after_data) values(NEW.plan_id,NEW.updated_by,'Taxa',before_value,after_value);
 end if;
 return NEW;
end $$;
create trigger pricing_plan_history after update on pricing_plans for each row execute function record_pricing_plan_edit();
create trigger pricing_group_history after insert or update on service_price_groups for each row execute function record_pricing_group_edit();
create trigger pricing_fee_history after insert or update on plan_fee_assignments for each row execute function record_pricing_fee_edit();
