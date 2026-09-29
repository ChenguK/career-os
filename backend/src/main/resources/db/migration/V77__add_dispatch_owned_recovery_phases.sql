alter table text_restoration_authorizations add column human_intervention_recovery_dispatch_attempt_id bigint references human_intervention_recovery_dispatch_attempts(id);
alter table material_upload_authorizations add column human_intervention_recovery_dispatch_attempt_id bigint references human_intervention_recovery_dispatch_attempts(id);
alter table material_upload_byte_capabilities add column human_intervention_recovery_dispatch_attempt_id bigint references human_intervention_recovery_dispatch_attempts(id);
alter table material_upload_results add column human_intervention_recovery_dispatch_attempt_id bigint references human_intervention_recovery_dispatch_attempts(id);
alter table material_upload_provider_verifications add column human_intervention_recovery_dispatch_attempt_id bigint references human_intervention_recovery_dispatch_attempts(id);
alter table application_human_review_tasks add column human_intervention_recovery_dispatch_attempt_id bigint references human_intervention_recovery_dispatch_attempts(id);
alter table human_intervention_recovery_dispatch_attempts add column reconstruction_phase varchar(48) not null default 'DISPATCH_ACQUIRED';

create unique index uq_recovery_dispatch_restoration_authority on text_restoration_authorizations(human_intervention_recovery_dispatch_attempt_id) where human_intervention_recovery_dispatch_attempt_id is not null;
create unique index uq_recovery_dispatch_material_authority on material_upload_authorizations(human_intervention_recovery_dispatch_attempt_id) where human_intervention_recovery_dispatch_attempt_id is not null;

-- Reviewed 153N.3.5 reconciliation: the immutable records themselves prove 13/13
-- restoration results and the complete absence of material authority/result evidence.
do $$
begin
 if exists(select 1 from human_intervention_recovery_dispatch_attempts where id=25 and recovery_operation_id=1 and supervised_browser_session_id=195 and provider_interaction_started_at is not null)
    and exists(select 1 from text_restoration_authorizations where id=184 and human_intervention_recovery_operation_id=1 and consumed_at is not null)
    and (select count(*) from text_restoration_results where authorization_id=184 and outcome='RESTORED')=13
    and not exists(select 1 from material_upload_authorizations where human_intervention_recovery_operation_id=1) then
   update text_restoration_authorizations set human_intervention_recovery_dispatch_attempt_id=25 where id=184 and human_intervention_recovery_dispatch_attempt_id is null;
   update human_intervention_recovery_dispatch_attempts set reconstruction_phase='TEXT_RESTORATION_COMPLETED',state='FAILED',terminal_at=coalesce(terminal_at,now()),safe_classification='RECONSTRUCTION_ENDED_BEFORE_MATERIAL' where id=25;
 end if;
end $$;
