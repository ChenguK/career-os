alter table supervised_browser_sessions
    add column finalization_state varchar(20);

alter table supervised_browser_sessions
    add constraint ck_supervised_browser_finalization_state
    check (finalization_state is null or finalization_state in ('READY', 'BLOCKED', 'DISABLED', 'MISSING', 'AMBIGUOUS', 'INDETERMINATE'));
