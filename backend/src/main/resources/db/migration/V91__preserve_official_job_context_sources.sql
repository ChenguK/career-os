alter table job_context_observations add column source_url text;
alter table job_context_observations add column posting_url text;
alter table job_context_observations add column source_title text;
alter table job_context_observations add column full_text text;

create table question_assistance_drafts (
    id bigserial primary key,
    application_id bigint not null references applications(id),
    task_id bigint not null unique references application_human_review_tasks(id),
    packet_json text not null,
    created_at timestamptz not null default now()
);
