create table customer_fee_overrides (
    customer_id uuid not null,
    fee_id uuid not null,
    fee_version bigint not null,
    revision bigint not null,
    overrides jsonb not null,
    updated_at timestamptz not null default now(),
    updated_by text not null,
    primary key (customer_id, fee_id)
);
create table customer_fee_override_audit (
    id bigserial primary key,
    customer_id uuid not null,
    fee_id uuid not null,
    before_data jsonb,
    after_data jsonb not null,
    changed_by text not null,
    changed_at timestamptz not null default now()
);
