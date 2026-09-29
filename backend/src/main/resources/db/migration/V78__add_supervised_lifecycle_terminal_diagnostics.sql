alter table supervised_browser_sessions add column terminal_classification varchar(64);
alter table supervised_browser_sessions add column terminal_message varchar(240);
alter table supervised_browser_sessions add column terminal_observed_at timestamptz;

update supervised_browser_sessions
set terminal_classification=case state when 'ENDED' then 'COMPLETED' when 'CANCELLED' then 'EXPLICIT_CANCELLATION' else 'UNKNOWN_TERMINAL_FAILURE' end,
    terminal_message=case state when 'ENDED' then 'Supervised lifecycle completed' when 'CANCELLED' then 'Supervised lifecycle was cancelled' else 'Historical lifecycle ended without durable terminal diagnostics' end,
    terminal_observed_at=ended_at
where ended_at is not null;

alter table supervised_browser_sessions add constraint ck_supervised_lifecycle_terminal_diagnostics
check ((ended_at is null and terminal_classification is null and terminal_message is null and terminal_observed_at is null)
    or (ended_at is not null and terminal_classification is not null and terminal_observed_at is not null));
