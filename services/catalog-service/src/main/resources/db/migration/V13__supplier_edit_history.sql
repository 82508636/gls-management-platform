create table supplier_edit_history (
 id bigserial primary key, supplier_id uuid not null, actor varchar(255) not null,
 changed_at timestamptz not null default now(), before_data jsonb not null, after_data jsonb not null
);
create index idx_supplier_edit_history on supplier_edit_history(supplier_id,id desc);
create function record_supplier_edit() returns trigger language plpgsql as $$
begin
 if old.data is distinct from new.data or old.category_id is distinct from new.category_id or old.vat_country is distinct from new.vat_country or old.vat_number is distinct from new.vat_number then
  insert into supplier_edit_history(supplier_id,actor,before_data,after_data)
  values(new.id,new.updated_by,old.data || jsonb_build_object('categoryId',old.category_id,'vatCountry',old.vat_country,'vatNumber',old.vat_number),new.data || jsonb_build_object('categoryId',new.category_id,'vatCountry',new.vat_country,'vatNumber',new.vat_number));
 end if;
 return new;
end $$;
create trigger supplier_edit_history_trigger after update on suppliers for each row execute function record_supplier_edit();

create function record_supplier_detail_edit() returns trigger language plpgsql as $$
declare before_value jsonb := '{}'::jsonb; after_value jsonb; prefix text;
begin
 prefix := case when TG_TABLE_NAME='supplier_addresses' then 'Morada' else 'Certificado' end;
 after_value := to_jsonb(NEW) - array['id','supplier_id','document_content','version','created_at','created_by','updated_at','updated_by'];
 if TG_OP='UPDATE' then before_value := to_jsonb(OLD) - array['id','supplier_id','document_content','version','created_at','created_by','updated_at','updated_by']; end if;
 if before_value is distinct from after_value then
  insert into supplier_edit_history(supplier_id,actor,before_data,after_data)
  values(NEW.supplier_id,NEW.updated_by,jsonb_build_object(prefix,before_value),jsonb_build_object(prefix,after_value));
 end if;
 return NEW;
end $$;
create trigger supplier_address_history_trigger after insert or update on supplier_addresses for each row execute function record_supplier_detail_edit();
create trigger supplier_certificate_history_trigger after insert or update on supplier_certificates for each row execute function record_supplier_detail_edit();
