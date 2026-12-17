-- Existing records are quarantined until their organization is assigned explicitly.
alter table case_files add column organization_id varchar(64) not null default 'legacy-unassigned';
create index idx_case_files_organization_created on case_files(organization_id, created_at);
alter table case_files add constraint ux_case_files_id_organization unique(id, organization_id);

create table scoped_idempotency_records (
    organization_id varchar(64) not null,
    idempotency_key varchar(120) not null,
    request_hash char(66) not null,
    case_file_id uuid not null,
    request_hash_version integer not null,
    created_at timestamp with time zone not null default now(),
    primary key(organization_id, idempotency_key),
    constraint fk_idempotency_organization foreign key(case_file_id, organization_id)
        references case_files(id, organization_id)
);
insert into scoped_idempotency_records(organization_id,idempotency_key,request_hash,case_file_id,request_hash_version,created_at)
    select cf.organization_id, i.idempotency_key, i.request_hash, i.case_file_id, i.request_hash_version, i.created_at
    from idempotency_records i join case_files cf on cf.id = i.case_file_id;
drop table idempotency_records;
alter table scoped_idempotency_records rename to idempotency_records;
