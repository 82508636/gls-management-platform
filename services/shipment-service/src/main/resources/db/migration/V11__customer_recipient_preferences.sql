create table customer_recipient_preferences (
 customer_id uuid not null,
 source_key varchar(64) not null,
 designation varchar(200) not null,
 address varchar(500) not null,
 postal_code varchar(20) not null,
 locality varchar(120) not null,
 country varchar(2) not null,
 hidden boolean not null default false,
 revision bigint not null default 1,
 updated_at timestamptz not null default now(),
 updated_by varchar(200) not null,
 primary key(customer_id, source_key)
);
