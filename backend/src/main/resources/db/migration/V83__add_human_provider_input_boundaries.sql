create table human_provider_input_boundaries (
    id bigserial primary key,
    application_id bigint not null references applications(id),
    preparation_session_id bigint not null references application_preparation_sessions(id),
    snapshot_id bigint not null references form_observation_snapshots(id),
    preparation_approval_id bigint not null references preparation_approvals(id),
    approved_field_plan_id bigint not null references approved_field_plans(id),
    supervised_browser_session_id bigint not null references supervised_browser_sessions(id),
    human_review_task_id bigint not null unique references application_human_review_tasks(id),
    provider varchar(80) not null,
    form_external_key varchar(255) not null,
    external_group_id varchar(200) not null,
    reason_code varchar(100) not null,
    section_label varchar(160) not null,
    state varchar(40) not null check (state in ('WAITING_FOR_USER','USER_IN_CONTROL','HAND_BACK_REQUESTED','VALIDATING','COMPLETED','RECOVERY_REQUIRED','CANCELLED','FAILED')),
    presented_at timestamptz,
    hand_back_at timestamptz,
    validated_at timestamptz,
    validation_outcome varchar(40),
    created_at timestamptz not null default current_timestamp,
    updated_at timestamptz not null default current_timestamp,
    unique(supervised_browser_session_id,external_group_id)
);

create index ix_human_provider_input_lineage on human_provider_input_boundaries(application_id,preparation_session_id,snapshot_id);
comment on table human_provider_input_boundaries is 'Durable proof that an opaque provider-owned section was presented and validated without persisting its values.';
