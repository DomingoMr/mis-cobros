create table debt_notification_schedule (
    id uuid primary key,
    debt_id uuid not null references debts (id),
    sequence_number integer not null,
    scheduled_date date not null,
    channel varchar(30) not null,
    status varchar(30) not null,
    created_at timestamp with time zone not null default now(),
    updated_at timestamp with time zone not null default now(),
    unique (debt_id, sequence_number, channel),
    constraint debt_notification_schedule_sequence_positive check (sequence_number > 0)
);

create index idx_debt_notification_schedule_debt_id
    on debt_notification_schedule (debt_id);

create index idx_debt_notification_schedule_status_date
    on debt_notification_schedule (status, scheduled_date);
