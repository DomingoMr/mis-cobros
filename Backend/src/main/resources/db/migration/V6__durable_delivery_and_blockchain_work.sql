alter table idempotency_records add column request_hash_version integer not null default 1;

alter table blockchain_transactions add column operation_key varchar(180);
alter table blockchain_transactions add column payload_commitment char(66);
alter table blockchain_transactions add column signed_raw_transaction text;
alter table blockchain_transactions add column tx_nonce bigint;
alter table blockchain_transactions add column next_attempt_at timestamp with time zone not null default now();
alter table blockchain_transactions add column confirmed_at timestamp with time zone;
alter table blockchain_transactions add column receipt_block_number bigint;
alter table blockchain_transactions add column receipt_block_hash varchar(66);

-- Historical SENT means submitted, not receipt-verified. Never invent confirmation.
update blockchain_transactions set operation_key = concat('LEGACY:', cast(id as varchar)),
    payload_commitment = (select current_commitment from case_files where case_files.id = blockchain_transactions.case_file_id);
update blockchain_transactions set status = 'SUBMITTED' where status = 'SENT' and tx_hash is not null;
update blockchain_transactions set status = 'FAILED_FINAL',
    error_message = 'Historical operation without a persisted signed transaction; reconciliation required'
    where tx_hash is null and status in ('PENDING', 'SENT', 'FAILED_RETRYABLE');
update case_files set blockchain_status = 'SUBMITTED' where blockchain_status = 'SENT';
update case_files set blockchain_status = 'FAILED_FINAL' where blockchain_status in ('PENDING_ONCHAIN', 'FAILED_RETRYABLE');
update outbox_events set status = 'SUBMITTED' where status = 'SENT';
update outbox_events set status = 'FAILED_FINAL' where status in ('PENDING', 'FAILED_RETRYABLE');

alter table blockchain_transactions alter column operation_key set not null;
alter table blockchain_transactions alter column payload_commitment set not null;
alter table blockchain_transactions add constraint blockchain_signed_transaction_complete
    check (signed_raw_transaction is null or (tx_nonce is not null and tx_hash is not null));
alter table blockchain_transactions add constraint blockchain_nonce_nonnegative check (tx_nonce is null or tx_nonce >= 0);

create unique index ux_blockchain_operation_key on blockchain_transactions(operation_key);
create unique index ux_blockchain_relayer_nonce on blockchain_transactions(chain_id, from_address, tx_nonce);
create index idx_blockchain_work_due on blockchain_transactions(status, next_attempt_at);

create table application_locks (lock_name varchar(80) primary key);
insert into application_locks(lock_name) values ('blockchain-relayer');

alter table case_file_notification_schedule add column attempts integer not null default 0;
alter table case_file_notification_schedule add column attempt_id uuid;
alter table case_file_notification_schedule add column delivery_started_at timestamp with time zone;
alter table case_file_notification_schedule add column next_attempt_at timestamp with time zone not null default now();
create index idx_notification_delivery_due on case_file_notification_schedule(status, next_attempt_at);
