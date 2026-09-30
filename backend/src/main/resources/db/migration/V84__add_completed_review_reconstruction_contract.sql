alter table human_intervention_recovery_operations
    drop constraint ck_human_recovery_accepted_attachment_anchor;

alter table human_intervention_recovery_operations
    add constraint ck_human_recovery_authority_anchor check (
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
        or
        (recovery_classification = 'COMPLETED_REVIEW_RECONSTRUCTION'
            and predecessor_recovery_operation_id is null
            and predecessor_dispatch_attempt_id is null
            and accepted_material_id is null
            and accepted_material_authorization_id is null
            and accepted_upload_result_id is null
            and accepted_provider_verification_id is null
            and restore_approved_text
            and reconstruct_approved_material
            and create_supervised_lifecycle
            and return_to_human_boundary
            and submission_authorized = false)
    );

create unique index uq_human_recovery_active_completed_review
    on human_intervention_recovery_operations(application_id,recovery_scope_hash)
    where recovery_classification = 'COMPLETED_REVIEW_RECONSTRUCTION'
      and state in ('AUTHORIZATION_REQUIRED','AUTHORIZED','STARTING','IN_PROGRESS','WAITING_FOR_HUMAN');

comment on constraint ck_human_recovery_authority_anchor on human_intervention_recovery_operations is
    'Recovery classifications encode either exact accepted-provider evidence or a fresh completed-review user gesture; both are non-submission authorities.';
