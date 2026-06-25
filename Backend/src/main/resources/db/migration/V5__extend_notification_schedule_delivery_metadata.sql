alter table case_file_notification_schedule
    add column provider varchar(50);

alter table case_file_notification_schedule
    add column provider_message_id varchar(255);

alter table case_file_notification_schedule
    add column sent_at timestamp with time zone;

alter table case_file_notification_schedule
    add column last_error_message text;

create index idx_case_file_notification_schedule_provider_message
    on case_file_notification_schedule (provider, provider_message_id);
