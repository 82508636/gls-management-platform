create table customer_monthly_agreements (
 id uuid primary key,
 customer_id uuid not null references customers(id),
 designation varchar(200) not null,
 agreement_type varchar(10) not null check (agreement_type in ('FIXED','VARIABLE')),
 start_date date not null,
 end_date date not null check (end_date >= start_date),
 monthly_amount numeric(12,2) not null check (monthly_amount >= 0),
 vat_percent numeric(5,2) not null check (vat_percent >= 0 and vat_percent <= 100),
 active boolean not null,
 revision bigint not null default 1,
 created_at timestamptz not null default now(),
 created_by varchar(200) not null,
 updated_at timestamptz not null default now(),
 updated_by varchar(200) not null
);
create index idx_customer_monthly_agreements_customer on customer_monthly_agreements(customer_id, start_date desc);
create table customer_monthly_agreement_audit (
 id bigserial primary key,
 customer_id uuid not null,
 agreement_id uuid not null,
 before_data jsonb,
 after_data jsonb not null,
 changed_at timestamptz not null default now(),
 changed_by varchar(200) not null
);
