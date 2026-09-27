alter table material_upload_results add column supervised_browser_session_id bigint references supervised_browser_sessions(id);
create index idx_material_upload_results_browser_session on material_upload_results(supervised_browser_session_id);

create table material_verification_recovery_assessments (
    id bigserial primary key,
    application_id bigint not null references applications(id),
    preparation_session_id bigint not null references application_preparation_sessions(id),
    upload_result_id bigint not null unique references material_upload_results(id),
    provider_verification_id bigint not null unique references material_upload_provider_verifications(id),
    supervised_browser_session_id bigint not null references supervised_browser_sessions(id),
    evidence_durability varchar(24) not null check (evidence_durability in ('EPHEMERAL_BROWSER','DURABLE_PROVIDER','UNKNOWN')),
    recovery_disposition varchar(32) not null check (recovery_disposition in ('FRESH_AUTHORITY_REQUIRED','VERIFICATION_CONTINUABLE','UNDETERMINED')),
    reason_code varchar(80) not null,
    durable_provider_reference varchar(200),
    assessed_at timestamptz not null,
    created_at timestamptz not null default current_timestamp,
    check ((evidence_durability='EPHEMERAL_BROWSER' and recovery_disposition='FRESH_AUTHORITY_REQUIRED' and durable_provider_reference is null)
        or (evidence_durability='DURABLE_PROVIDER' and recovery_disposition='VERIFICATION_CONTINUABLE' and durable_provider_reference is not null)
        or (evidence_durability='UNKNOWN' and recovery_disposition='UNDETERMINED' and durable_provider_reference is null))
);
create index idx_material_verification_recovery_application_session
    on material_verification_recovery_assessments(application_id,preparation_session_id,id desc);
