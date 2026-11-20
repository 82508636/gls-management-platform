create table customer_edit_history (
 id bigserial primary key,
 customer_id uuid not null,
 actor varchar(200) not null,
 changed_at timestamptz not null default now(),
 changes jsonb not null
);
create index idx_customer_edit_history_customer on customer_edit_history(customer_id, id desc);
