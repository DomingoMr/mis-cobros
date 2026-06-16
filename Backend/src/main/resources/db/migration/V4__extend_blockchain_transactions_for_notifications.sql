alter table blockchain_transactions
    add column notification_schedule_id uuid;

alter table blockchain_transactions
    add column notification_sequence_number integer;

alter table blockchain_transactions
    add constraint fk_blockchain_transactions_notification_schedule
    foreign key (notification_schedule_id) references debt_notification_schedule (id);

create index idx_blockchain_transactions_debt_action_created_at
    on blockchain_transactions (debt_id, action, created_at);

create index idx_blockchain_transactions_notification_schedule
    on blockchain_transactions (notification_schedule_id);
