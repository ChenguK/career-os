alter table application_human_review_tasks
    add column supervised_browser_session_id bigint references supervised_browser_sessions(id),
    add column intervention_state varchar(32),
    add column boundary_key varchar(96),
    add column hand_back_requested_at timestamptz,
    add column recovery_required_at timestamptz,
    add column recovery_reason_code varchar(100),
    add column terminal_failure_classification varchar(100);

alter table application_human_review_tasks add constraint chk_human_intervention_state
    check (intervention_state is null or intervention_state in
        ('PENDING_USER','USER_IN_CONTROL','HAND_BACK_REQUESTED','RESUMING','COMPLETED','RECOVERY_REQUIRED','CANCELLED','FAILED'));

create index idx_human_review_supervised_session
    on application_human_review_tasks(supervised_browser_session_id);

create unique index uq_human_review_unresolved_boundary
    on application_human_review_tasks(supervised_browser_session_id,boundary_key)
    where supervised_browser_session_id is not null and boundary_key is not null and state <> 'RESOLVED';

create table human_intervention_events (
    id bigserial primary key,
    human_review_task_id bigint not null references application_human_review_tasks(id),
    supervised_browser_session_id bigint references supervised_browser_sessions(id),
    event_type varchar(50) not null,
    previous_intervention_state varchar(32),
    resulting_intervention_state varchar(32) not null,
    reason_code varchar(100),
    safe_metadata_json jsonb,
    created_at timestamptz not null default current_timestamp,
    check (previous_intervention_state is null or previous_intervention_state in
        ('PENDING_USER','USER_IN_CONTROL','HAND_BACK_REQUESTED','RESUMING','COMPLETED','RECOVERY_REQUIRED','CANCELLED','FAILED')),
    check (resulting_intervention_state in
        ('PENDING_USER','USER_IN_CONTROL','HAND_BACK_REQUESTED','RESUMING','COMPLETED','RECOVERY_REQUIRED','CANCELLED','FAILED'))
);

create index idx_human_intervention_events_task
    on human_intervention_events(human_review_task_id,id);
create index idx_human_intervention_events_lifecycle
    on human_intervention_events(supervised_browser_session_id,id);

comment on column application_human_review_tasks.boundary_key is
    'Non-secret provider-neutral identity for one logical human boundary within its owning lifecycle.';
comment on table human_intervention_events is
    'Append-only compact audit history; raw browser content, secrets, and material bytes are prohibited.';
