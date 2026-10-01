-- A completed opaque provider section is durable human work.  Older workers could
-- subsequently rewrite its task to RECOVERY_REQUIRED when the browser was lost.
-- Reconcile only exact completed-boundary ownership with an already-ended lifecycle.
update application_human_review_tasks t
set state = 'RESOLVED',
    intervention_state = 'COMPLETED',
    resolved_at = coalesce(t.resolved_at, b.validated_at),
    updated_at = now()
from human_provider_input_boundaries b
join supervised_browser_sessions s on s.id = b.supervised_browser_session_id
where t.id = b.human_review_task_id
  and b.state = 'COMPLETED'
  and b.validation_outcome = 'HUMAN_COMPLETED_PROVIDER_OPAQUE'
  and s.ended_at is not null
  and t.state <> 'RESOLVED';

update human_provider_input_boundaries b
set post_completion_state = 'FAILED_BROWSER_LOST',
    post_completion_failure_classification = coalesce(s.terminal_classification, 'HISTORICAL_FAILURE_DETAIL_UNAVAILABLE'),
    next_boundary = coalesce(b.next_boundary, 'FINAL_APPLICATION_REVIEW'),
    post_completion_observed_at = coalesce(b.post_completion_observed_at, s.ended_at),
    updated_at = now()
from supervised_browser_sessions s
where s.id = b.supervised_browser_session_id
  and b.state = 'COMPLETED'
  and b.validation_outcome = 'HUMAN_COMPLETED_PROVIDER_OPAQUE'
  and s.ended_at is not null
  and b.post_completion_state is null;

update human_intervention_recovery_dispatch_attempts d
set state = 'FAILED',
    safe_classification = 'WORKER_PROCESS_EXITED_AFTER_PROVIDER_BOUNDARY',
    terminal_at = coalesce(d.terminal_at, s.ended_at),
    updated_at = now()
from supervised_browser_sessions s
where s.id = d.supervised_browser_session_id
  and s.ended_at is not null
  and d.state = 'WAITING_FOR_HUMAN';

update human_intervention_recovery_operations o
set state = 'FAILED',
    failure_classification = 'FAILED_BROWSER_LOST_AFTER_COMPLETED_HUMAN_BOUNDARY',
    failed_at = coalesce(o.failed_at, s.ended_at),
    updated_at = now()
from supervised_browser_sessions s
where s.id = o.resulting_supervised_browser_session_id
  and s.ended_at is not null
  and o.state = 'WAITING_FOR_HUMAN'
  and exists (
      select 1 from human_provider_input_boundaries b
      where b.supervised_browser_session_id = s.id
        and b.state = 'COMPLETED'
        and b.validation_outcome = 'HUMAN_COMPLETED_PROVIDER_OPAQUE'
  );
