-- A backend restart can outlive the in-memory worker callback.  An ended owned
-- lifecycle is authoritative proof that its WAITING operation is no longer live.
update human_intervention_recovery_operations o
set state = 'FAILED',
    failure_classification = case
        when exists (
            select 1 from human_provider_input_boundaries b
            where b.supervised_browser_session_id = s.id
              and b.state = 'COMPLETED'
              and b.validation_outcome = 'HUMAN_COMPLETED_PROVIDER_OPAQUE'
        ) then 'FAILED_BROWSER_LOST_AFTER_COMPLETED_HUMAN_BOUNDARY'
        else 'FAILED_BROWSER_LOST_BEFORE_HUMAN_COMPLETION'
    end,
    failed_at = coalesce(o.failed_at, s.ended_at),
    updated_at = now()
from supervised_browser_sessions s
where s.id = o.resulting_supervised_browser_session_id
  and s.ended_at is not null
  and o.state = 'WAITING_FOR_HUMAN';
