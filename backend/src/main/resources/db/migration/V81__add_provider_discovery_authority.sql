create table provider_discovery_authorizations (
    id bigserial primary key,
    application_id bigint not null references applications(id),
    preparation_session_id bigint not null references application_preparation_sessions(id),
    predecessor_snapshot_id bigint not null references form_observation_snapshots(id),
    authorized_group_ids_json text not null,
    maximum_structural_instantiations integer not null check (maximum_structural_instantiations between 1 and 8),
    status varchar(24) not null check (status in ('AUTHORIZED','IN_PROGRESS','COMPLETED','FAILED','EXPIRED')),
    navigation_authorized boolean not null default true check (navigation_authorized),
    inspection_authorized boolean not null default true check (inspection_authorized),
    disclosure_discovery_authorized boolean not null default true check (disclosure_discovery_authorized),
    repeatable_group_discovery_authorized boolean not null default true check (repeatable_group_discovery_authorized),
    answer_mutation_authorized boolean not null default false check (not answer_mutation_authorized),
    material_access_authorized boolean not null default false check (not material_access_authorized),
    captcha_authorized boolean not null default false check (not captcha_authorized),
    authentication_change_authorized boolean not null default false check (not authentication_change_authorized),
    submission_authorized boolean not null default false check (not submission_authorized),
    authorized_at timestamptz not null,
    expires_at timestamptz not null,
    begun_at timestamptz,
    completed_at timestamptz,
    failure_code varchar(100),
    created_at timestamptz not null default now(),
    constraint ck_provider_discovery_expiry check (expires_at > authorized_at)
);

create unique index uq_active_provider_discovery_authority
    on provider_discovery_authorizations(application_id)
    where status in ('AUTHORIZED','IN_PROGRESS');

create table provider_discovery_results (
    id bigserial primary key,
    authorization_id bigint not null unique references provider_discovery_authorizations(id),
    predecessor_snapshot_id bigint not null references form_observation_snapshots(id),
    successor_snapshot_id bigint not null unique references form_observation_snapshots(id),
    structural_evidence_json text not null,
    structural_mutation_retained boolean not null,
    reverted_and_verified boolean not null,
    answer_mutation_count integer not null check (answer_mutation_count = 0),
    material_interaction_count integer not null check (material_interaction_count = 0),
    submission_interaction_count integer not null check (submission_interaction_count = 0),
    observed_at timestamptz not null,
    created_at timestamptz not null default now(),
    constraint ck_provider_discovery_reversal_truth check
      (not reverted_and_verified or not structural_mutation_retained)
);

comment on table provider_discovery_authorizations is
  'Narrow authority for provider observation and bounded structural discovery only; never preparation, material access, CAPTCHA, authentication, or submission.';
comment on column provider_discovery_results.structural_mutation_retained is
  'True when a discovery-created blank provider group could not be safely reverted and remains on the provider page.';
