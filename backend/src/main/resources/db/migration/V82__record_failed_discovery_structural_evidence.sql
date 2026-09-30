alter table provider_discovery_authorizations
    add column failure_structural_evidence_json text,
    add column failure_structural_mutation_retained boolean not null default false;

comment on column provider_discovery_authorizations.failure_structural_evidence_json is
  'Bounded structural evidence recorded when discovery fails after an authorized structural action.';
