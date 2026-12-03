-- Intake precedes a canonical application. Keep one supervised lifecycle with explicit exclusive ownership.
alter table supervised_browser_sessions alter column application_id drop not null;
alter table supervised_browser_sessions alter column preparation_session_id drop not null;
alter table supervised_browser_sessions add column intake_url varchar(1000);
alter table supervised_browser_sessions add column intake_result_json text;
alter table supervised_browser_sessions add column intake_worker_hash varchar(64);
alter table supervised_browser_sessions add column intake_controller_seen_at timestamptz;
alter table supervised_browser_sessions add column intake_launch_claimed boolean not null default false;
alter table supervised_browser_sessions add constraint ck_supervised_session_owner check (
 (application_id is not null and preparation_session_id is not null and intake_url is null)
 or (application_id is null and preparation_session_id is null and intake_url is not null and intake_worker_hash is not null)
);
