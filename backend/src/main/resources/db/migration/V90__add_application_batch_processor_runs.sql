create table application_batch_processor_runs (
    id bigserial primary key,
    batch_id bigint not null references automation_batches(id),
    state varchar(24) not null check (state in ('STARTING','RUNNING','COMPLETED','FAILED')),
    worker_pid bigint,
    started_at timestamptz,
    finished_at timestamptz,
    exit_code integer,
    safe_failure varchar(200),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create unique index uq_application_batch_processor_active
    on application_batch_processor_runs(batch_id)
    where state in ('STARTING','RUNNING');

create index ix_application_batch_processor_batch
    on application_batch_processor_runs(batch_id, id desc);
