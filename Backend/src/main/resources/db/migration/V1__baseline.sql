create table app_schema_version (
    id smallint primary key,
    description varchar(120) not null,
    created_at timestamp with time zone not null default now()
);

insert into app_schema_version (id, description)
values (1, 'MC Fintech Notificaciones backend baseline schema');
