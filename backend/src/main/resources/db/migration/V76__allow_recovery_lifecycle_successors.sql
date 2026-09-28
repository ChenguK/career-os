drop index uq_human_recovery_lifecycle;

create unique index uq_human_recovery_active_lifecycle
    on supervised_browser_sessions(human_intervention_recovery_operation_id)
    where human_intervention_recovery_operation_id is not null
      and ended_at is null;

comment on index uq_human_recovery_active_lifecycle is
    'A recovery operation may retain ended lifecycle history but may own at most one active supervised lifecycle.';
