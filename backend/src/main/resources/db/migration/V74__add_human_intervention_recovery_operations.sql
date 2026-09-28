create table human_intervention_recovery_operations (
    id bigserial primary key,
    application_id bigint not null references applications(id),
    preparation_session_id bigint not null references application_preparation_sessions(id),
    source_human_review_task_id bigint not null references application_human_review_tasks(id),
    historical_supervised_browser_session_id bigint not null references supervised_browser_sessions(id),
    recovery_assessment_id bigint references material_verification_recovery_assessments(id),
    snapshot_id bigint not null references form_observation_snapshots(id),
    snapshot_fingerprint varchar(64) not null check (snapshot_fingerprint ~ '^[0-9a-f]{64}$'),
    preparation_approval_id bigint not null references preparation_approvals(id),
    approval_version integer not null,
    approved_field_plan_id bigint not null references approved_field_plans(id),
    approved_plan_hash varchar(64) not null check (approved_plan_hash ~ '^[0-9a-f]{64}$'),
    idempotency_key varchar(64) not null unique check (idempotency_key ~ '^[0-9a-f]{64}$'),
    recovery_scope_hash varchar(64) not null check (recovery_scope_hash ~ '^[0-9a-f]{64}$'),
    restore_approved_text boolean not null,
    reconstruct_approved_material boolean not null,
    create_supervised_lifecycle boolean not null,
    return_to_human_boundary boolean not null,
    submission_authorized boolean not null default false check (submission_authorized = false),
    state varchar(32) not null check (state in ('AUTHORIZATION_REQUIRED','AUTHORIZED','STARTING','IN_PROGRESS','WAITING_FOR_HUMAN','COMPLETED','FAILED','CANCELLED')),
    requested_at timestamptz not null,
    authorized_at timestamptz,
    authorized_by varchar(200),
    authorization_expires_at timestamptz,
    started_at timestamptz,
    completed_at timestamptz,
    failed_at timestamptz,
    failure_classification varchar(100),
    resulting_supervised_browser_session_id bigint unique references supervised_browser_sessions(id),
    resulting_human_review_task_id bigint unique references application_human_review_tasks(id),
    created_at timestamptz not null default current_timestamp,
    updated_at timestamptz not null default current_timestamp,
    check ((authorized_at is null) = (authorized_by is null)),
    check (authorization_expires_at is null or authorized_at is not null)
);

create unique index uq_human_recovery_nonterminal_scope
    on human_intervention_recovery_operations(source_human_review_task_id,recovery_scope_hash)
    where state in ('AUTHORIZATION_REQUIRED','AUTHORIZED','STARTING','IN_PROGRESS','WAITING_FOR_HUMAN');
create index idx_human_recovery_application on human_intervention_recovery_operations(application_id,created_at desc,id desc);
create index idx_human_recovery_session on human_intervention_recovery_operations(preparation_session_id,id desc);

alter table supervised_browser_sessions add column human_intervention_recovery_operation_id bigint references human_intervention_recovery_operations(id);
alter table text_restoration_authorizations add column human_intervention_recovery_operation_id bigint references human_intervention_recovery_operations(id);
alter table material_upload_authorizations add column human_intervention_recovery_operation_id bigint references human_intervention_recovery_operations(id);
alter table material_upload_byte_capabilities add column human_intervention_recovery_operation_id bigint references human_intervention_recovery_operations(id);
alter table application_human_review_tasks add column human_intervention_recovery_operation_id bigint references human_intervention_recovery_operations(id);
alter table material_upload_provider_verifications
    add column human_intervention_recovery_operation_id bigint references human_intervention_recovery_operations(id),
    add column observed_filename varchar(255),
    add column observed_file_size bigint,
    add column observed_mime_type varchar(120),
    add column observed_provider_field_id varchar(200),
    add column displayed_filename_match boolean;

create unique index uq_human_recovery_lifecycle on supervised_browser_sessions(human_intervention_recovery_operation_id) where human_intervention_recovery_operation_id is not null;
create unique index uq_human_recovery_replacement_task on application_human_review_tasks(human_intervention_recovery_operation_id) where human_intervention_recovery_operation_id is not null;
create index idx_human_recovery_restoration on text_restoration_authorizations(human_intervention_recovery_operation_id) where human_intervention_recovery_operation_id is not null;
create index idx_human_recovery_material on material_upload_authorizations(human_intervention_recovery_operation_id) where human_intervention_recovery_operation_id is not null;
create index idx_human_recovery_bytes on material_upload_byte_capabilities(human_intervention_recovery_operation_id) where human_intervention_recovery_operation_id is not null;

create function prevent_recovery_ownership_rebinding() returns trigger language plpgsql as $$
begin
  if old.human_intervention_recovery_operation_id is not null and
     new.human_intervention_recovery_operation_id is distinct from old.human_intervention_recovery_operation_id then
    raise exception 'human intervention recovery ownership is immutable';
  end if;
  return new;
end $$;

create trigger trg_recovery_owner_lifecycle before update on supervised_browser_sessions for each row execute function prevent_recovery_ownership_rebinding();
create trigger trg_recovery_owner_restoration before update on text_restoration_authorizations for each row execute function prevent_recovery_ownership_rebinding();
create trigger trg_recovery_owner_material before update on material_upload_authorizations for each row execute function prevent_recovery_ownership_rebinding();
create trigger trg_recovery_owner_bytes before update on material_upload_byte_capabilities for each row execute function prevent_recovery_ownership_rebinding();
create trigger trg_recovery_owner_task before update on application_human_review_tasks for each row execute function prevent_recovery_ownership_rebinding();

comment on table human_intervention_recovery_operations is 'Durable provider-neutral authority and execution history for reconstructing a lost human-intervention boundary; never contains browser state or secrets.';
comment on column human_intervention_recovery_operations.submission_authorized is 'Explicit invariant: human-intervention recovery never grants submission authority.';
comment on column material_upload_provider_verifications.displayed_filename_match is 'Optional future provider-visible filename correlation; null when not observed.';
