-- No legacy activity is inferred. Set only when a classified observation is adopted.
alter table application_questions add column observed_active boolean;
