create table human_intervention_recovery_dispatch_attempts (
    id bigserial primary key,
    recovery_operation_id bigint not null references human_intervention_recovery_operations(id),
    dispatch_id uuid not null unique,
    attempt_ordinal integer not null check (attempt_ordinal > 0),
    state varchar(40) not null check (state in ('CREATED','CLAIMED','WORKER_ACKNOWLEDGED','PROVIDER_INTERACTION_STARTED','WAITING_FOR_HUMAN','COMPLETED','FAILED','ABANDONED')),
    claimant_id varchar(200), worker_id varchar(200),
    created_at timestamptz not null, claimed_at timestamptz,
    lease_expires_at timestamptz, heartbeat_at timestamptz,
    worker_acknowledged_at timestamptz, provider_interaction_started_at timestamptz,
    supervised_browser_session_id bigint unique references supervised_browser_sessions(id),
    terminal_at timestamptz, safe_classification varchar(100), updated_at timestamptz not null,
    unique (recovery_operation_id, attempt_ordinal),
    check ((claimed_at is null) = (claimant_id is null)),
    check (worker_acknowledged_at is null or worker_id is not null),
    check (provider_interaction_started_at is null or worker_acknowledged_at is not null)
);
create unique index uq_human_recovery_active_dispatch on human_intervention_recovery_dispatch_attempts(recovery_operation_id)
 where state in ('CREATED','CLAIMED','WORKER_ACKNOWLEDGED','PROVIDER_INTERACTION_STARTED','WAITING_FOR_HUMAN');

create table human_intervention_recovery_dispatch_reconciliations (
 id bigserial primary key,
 recovery_operation_id bigint not null unique references human_intervention_recovery_operations(id),
 classification varchar(80) not null check (classification = 'PRE_SCHEMA75_NO_DISPATCH_OR_PROVIDER_INTERACTION'),
 reviewed_by varchar(200) not null, reviewed_at timestamptz not null, evidence_summary varchar(500) not null
);

alter table supervised_browser_sessions add column human_intervention_recovery_dispatch_attempt_id bigint unique references human_intervention_recovery_dispatch_attempts(id);

create function prevent_recovery_dispatch_rebinding() returns trigger language plpgsql as $$
begin
 if old.human_intervention_recovery_dispatch_attempt_id is not null and new.human_intervention_recovery_dispatch_attempt_id is distinct from old.human_intervention_recovery_dispatch_attempt_id then
  raise exception 'human intervention recovery dispatch ownership is immutable';
 end if;
 return new;
end $$;
create trigger trg_recovery_dispatch_owner_lifecycle before update on supervised_browser_sessions for each row execute function prevent_recovery_dispatch_rebinding();

comment on table human_intervention_recovery_dispatch_attempts is 'Durable provider-neutral execution ownership for an authorized recovery operation.';
comment on column human_intervention_recovery_dispatch_attempts.provider_interaction_started_at is 'Pre-mutation boundary after which lease expiry never permits blind redispatch.';
comment on table human_intervention_recovery_dispatch_reconciliations is 'Reviewed pre-Schema-75 evidence that a started operation never reached worker or provider dispatch.';
