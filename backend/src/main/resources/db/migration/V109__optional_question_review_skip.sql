-- A skip is scoped to an observed version and never grants answer or execution approval.
alter table application_questions add column review_skipped_fingerprint varchar(64);
