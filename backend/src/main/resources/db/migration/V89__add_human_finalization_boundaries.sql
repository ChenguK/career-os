create table human_finalization_boundaries (
    id bigserial primary key,
    application_id bigint not null references applications(id),
    preparation_session_id bigint not null references application_preparation_sessions(id),
    snapshot_id bigint not null references form_observation_snapshots(id),
    preparation_approval_id bigint not null references preparation_approvals(id),
    approved_field_plan_id bigint not null references approved_field_plans(id),
    supervised_browser_session_id bigint references supervised_browser_sessions(id),
    human_review_task_id bigint references application_human_review_tasks(id),
    provider varchar(80) not null,
    form_external_key varchar(255) not null,
    execution_mode varchar(32) not null check (execution_mode in ('AUTONOMOUS','SUPERVISED_SUBMISSION','HUMAN_FINALIZATION','MANUAL')),
    prepared_summary jsonb not null,
    human_owned_actions jsonb not null,
    state varchar(32) not null check (state in ('ACTIVE','USER_CONFIRMED_SUBMITTED','NOT_SUBMITTED','SUBMISSION_UNCERTAIN','BROWSER_LOST')),
    browser_live_at_transfer boolean not null,
    transferred_at timestamptz not null,
    submission_outcome varchar(40),
    outcome_provenance varchar(40),
    outcome_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique(supervised_browser_session_id)
);
create index ix_human_finalization_application on human_finalization_boundaries(application_id, id desc);
comment on table human_finalization_boundaries is 'Provider-neutral transfer of a prepared live application to uninterrupted user-owned finalization.';
