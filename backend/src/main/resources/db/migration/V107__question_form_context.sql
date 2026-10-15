-- Nullable metadata leaves historical question provenance unchanged.
alter table observed_questions add column question_context text;
alter table application_questions add column question_context text;
alter table application_questions add column observed_fingerprint varchar(64);
alter table application_question_answer_history add column question_context text;
alter table application_question_answer_history add column observed_fingerprint varchar(64);
