alter table debt_notification_schedule
    add column provider varchar(50);

alter table debt_notification_schedule
    add column provider_message_id varchar(255);

alter table debt_notification_schedule
    add column sent_at timestamp with time zone;

alter table debt_notification_schedule
    add column last_error_message text;

create index idx_debt_notification_schedule_provider_message
    on debt_notification_schedule (provider, provider_message_id);
