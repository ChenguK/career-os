alter table human_provider_input_boundaries
    add column return_channel_ready_at timestamptz,
    add column worker_waiting_at timestamptz,
    add column controller_resolvable_at timestamptz,
    add column completion_disposition varchar(40),
    add column semantic_content_validated boolean not null default false;

alter table application_human_review_tasks
    add column return_channel_ready_at timestamptz,
    add column worker_waiting_at timestamptz,
    add column controller_resolvable_at timestamptz;

alter table human_provider_input_boundaries drop constraint human_provider_input_boundaries_state_check;
alter table human_provider_input_boundaries add constraint human_provider_input_boundaries_state_check
    check (state in ('PREPARING_RETURN_CHANNEL','WAITING_FOR_USER','USER_IN_CONTROL','HAND_BACK_REQUESTED','VALIDATING','COMPLETED','RECOVERY_REQUIRED','CANCELLED','FAILED'));
alter table human_provider_input_boundaries add constraint ck_human_provider_completion_disposition
    check (completion_disposition is null or completion_disposition in ('COMPLETED_DIRECTLY','INTENTIONALLY_LEFT_UNUSED'));

create table user_owned_projects (
    id bigserial primary key,
    source_application_id bigint references applications(id),
    source_human_provider_boundary_id bigint references human_provider_input_boundaries(id),
    project_name varchar(200) not null,
    project_url varchar(1000),
    project_description text,
    provenance varchar(32) not null check (provenance='USER_AUTHORED'),
    created_at timestamptz not null default current_timestamp,
    updated_at timestamptz not null default current_timestamp,
    check (length(trim(project_name))>0),
    check (project_url is null or length(trim(project_url))>0),
    check (project_description is null or length(trim(project_description))>0)
);
create index ix_user_owned_projects_updated on user_owned_projects(updated_at desc,id desc);

comment on table user_owned_projects is
    'User-authored reusable semantic project records. IDs are CareerOS-owned and never represent provider controls or DOM positions.';
comment on column user_owned_projects.provenance is
    'Explicit authorship provenance; records are never populated by scraping a provider-owned human section.';
