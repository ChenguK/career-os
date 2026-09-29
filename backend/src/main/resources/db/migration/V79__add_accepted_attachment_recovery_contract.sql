alter table human_intervention_recovery_operations
    add column recovery_classification varchar(96),
    add column predecessor_recovery_operation_id bigint references human_intervention_recovery_operations(id),
    add column predecessor_dispatch_attempt_id bigint references human_intervention_recovery_dispatch_attempts(id),
    add column accepted_material_id bigint references career_materials(id),
    add column accepted_material_authorization_id bigint references material_upload_authorizations(id),
    add column accepted_upload_result_id bigint references material_upload_results(id),
    add column accepted_provider_verification_id bigint references material_upload_provider_verifications(id);

alter table human_intervention_recovery_operations
    add constraint ck_human_recovery_accepted_attachment_anchor check (
        (recovery_classification is null
            and predecessor_recovery_operation_id is null
            and predecessor_dispatch_attempt_id is null
            and accepted_material_id is null
            and accepted_material_authorization_id is null
            and accepted_upload_result_id is null
            and accepted_provider_verification_id is null)
        or
        (recovery_classification = 'ATTACHMENT_VERIFIED_BROWSER_LOST_BEFORE_HUMAN_COMPLETION'
            and predecessor_recovery_operation_id is not null
            and predecessor_dispatch_attempt_id is not null
            and accepted_material_id is not null
            and accepted_material_authorization_id is not null
            and accepted_upload_result_id is not null
            and accepted_provider_verification_id is not null
            and submission_authorized = false)
    );

create unique index uq_human_recovery_active_accepted_anchor
    on human_intervention_recovery_operations(
        source_human_review_task_id,
        accepted_provider_verification_id,
        recovery_scope_hash
    )
    where recovery_classification = 'ATTACHMENT_VERIFIED_BROWSER_LOST_BEFORE_HUMAN_COMPLETION'
      and state in ('AUTHORIZATION_REQUIRED','AUTHORIZED','STARTING','IN_PROGRESS','WAITING_FOR_HUMAN');

comment on column human_intervention_recovery_operations.recovery_classification is
    'Provider-neutral durable recovery reason; null only for operations created before Schema 79.';
comment on column human_intervention_recovery_operations.accepted_provider_verification_id is
    'Exact positive provider evidence anchoring an accepted-attachment browser-loss successor; never implies reusable browser state.';
