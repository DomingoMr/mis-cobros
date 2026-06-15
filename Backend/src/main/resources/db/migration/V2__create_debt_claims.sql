create table debts (
    id uuid primary key,
    status varchar(30) not null,
    blockchain_status varchar(30) not null,
    current_version integer not null,

    debtor_name varchar(180) not null,
    debtor_tax_id varchar(32) not null,
    debtor_postal_address varchar(300) not null,
    debtor_email varchar(180) not null,
    debtor_phone varchar(40) not null,

    creditor_email varchar(180) not null,
    creditor_phone varchar(40) not null,
    creditor_iban varchar(40) not null,

    amount numeric(14, 2) not null,
    origin_date date not null,
    reason text not null,

    disclaimer_accepted boolean not null,
    disclaimer_accepted_at timestamp with time zone not null,

    onchain_debt_id char(66) not null unique,
    current_commitment char(66) not null,
    commitment_algorithm varchar(80) not null,
    commitment_key_id varchar(120) not null,
    commitment_schema_version integer not null,

    created_at timestamp with time zone not null default now(),
    updated_at timestamp with time zone not null default now(),

    constraint debts_amount_positive check (amount > 0),
    constraint debts_disclaimer_required check (disclaimer_accepted = true)
);

create index idx_debts_status on debts (status);
create index idx_debts_blockchain_status on debts (blockchain_status);
create index idx_debts_created_at on debts (created_at);

create table debt_versions (
    id uuid primary key,
    debt_id uuid not null references debts (id),
    version integer not null,
    payload_digest char(66) not null,
    salt bytea not null,
    commitment char(66) not null,
    commitment_algorithm varchar(80) not null,
    commitment_key_id varchar(120) not null,
    commitment_schema_version integer not null,
    created_at timestamp with time zone not null default now(),
    unique (debt_id, version)
);

create table blockchain_transactions (
    id uuid primary key,
    debt_id uuid not null references debts (id),
    action varchar(40) not null,
    status varchar(40) not null,
    chain_id bigint,
    contract_address varchar(42),
    from_address varchar(42),
    tx_hash varchar(80),
    error_message text,
    attempts integer not null default 0,
    created_at timestamp with time zone not null default now(),
    updated_at timestamp with time zone not null default now()
);

create index idx_blockchain_transactions_debt_id on blockchain_transactions (debt_id);
create index idx_blockchain_transactions_status on blockchain_transactions (status);
create unique index ux_blockchain_transactions_tx_hash
    on blockchain_transactions (tx_hash);

create table outbox_events (
    id uuid primary key,
    aggregate_id uuid not null,
    event_type varchar(80) not null,
    payload text not null,
    status varchar(40) not null,
    attempts integer not null default 0,
    created_at timestamp with time zone not null default now(),
    updated_at timestamp with time zone not null default now()
);

create index idx_outbox_events_status_created_at on outbox_events (status, created_at);

create table audit_log (
    id uuid primary key,
    aggregate_id uuid,
    action varchar(80) not null,
    actor varchar(120) not null,
    details text not null,
    created_at timestamp with time zone not null default now()
);

create index idx_audit_log_aggregate_id on audit_log (aggregate_id);

create table idempotency_records (
    idempotency_key varchar(120) primary key,
    request_hash char(66) not null,
    debt_id uuid not null references debts (id),
    created_at timestamp with time zone not null default now()
);
