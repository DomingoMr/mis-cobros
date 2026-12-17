create table case_file_notification_schedule (
    id uuid primary key,
    case_file_id uuid not null references case_files (id),
    sequence_number integer not null,
    scheduled_date date not null,
    channel varchar(30) not null,
    status varchar(30) not null,
    created_at timestamp with time zone not null default now(),
    updated_at timestamp with time zone not null default now(),
    unique (case_file_id, sequence_number, channel),
    constraint case_file_notification_schedule_sequence_positive check (sequence_number > 0)
);

create index idx_case_file_notification_schedule_case_file_id
    on case_file_notification_schedule (case_file_id);

create index idx_case_file_notification_schedule_status_date
    on case_file_notification_schedule (status, scheduled_date);
