create table case_files (
    id uuid primary key,
    status varchar(30) not null,
    blockchain_status varchar(30) not null,
    current_version integer not null,

    case_number varchar(80) not null,
    procedure_type varchar(120) not null,
    document_category varchar(120) not null,
    subject varchar(220) not null,
    description text not null,
    responsible_unit varchar(160) not null,
    responsible_person varchar(160) not null,

    recipient_name varchar(180) not null,
    recipient_tax_id varchar(32) not null,
    recipient_postal_address varchar(300) not null,
    recipient_email varchar(180) not null,
    recipient_phone varchar(40) not null,

    issuing_administration varchar(180) not null,
    issuing_unit varchar(160) not null,
    sender_email varchar(180) not null,
    sender_phone varchar(40) not null,

    communication_title varchar(220) not null,
    communication_body text not null,
    template_name varchar(120) not null,
    priority varchar(30) not null,
    response_deadline date not null,

    evidence_notice_accepted boolean not null,
    evidence_notice_accepted_at timestamp with time zone not null,

    onchain_record_id char(66) not null unique,
    current_commitment char(66) not null,
    commitment_algorithm varchar(80) not null,
    commitment_key_id varchar(120) not null,
    commitment_schema_version integer not null,

    created_at timestamp with time zone not null default now(),
    updated_at timestamp with time zone not null default now(),

    constraint case_files_evidence_notice_required check (evidence_notice_accepted = true)
);

create index idx_case_files_status on case_files (status);
create index idx_case_files_blockchain_status on case_files (blockchain_status);
create index idx_case_files_response_deadline on case_files (response_deadline);
create index idx_case_files_created_at on case_files (created_at);

create table case_file_versions (
    id uuid primary key,
    case_file_id uuid not null references case_files (id),
    version integer not null,
    payload_digest char(66) not null,
    salt bytea not null,
    commitment char(66) not null,
    commitment_algorithm varchar(80) not null,
    commitment_key_id varchar(120) not null,
    commitment_schema_version integer not null,
    created_at timestamp with time zone not null default now(),
    unique (case_file_id, version)
);

create table blockchain_transactions (
    id uuid primary key,
    case_file_id uuid not null references case_files (id),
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

create index idx_blockchain_transactions_case_file_id on blockchain_transactions (case_file_id);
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
    case_file_id uuid not null references case_files (id),
    created_at timestamp with time zone not null default now()
);
