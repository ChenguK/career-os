-- Explicit ownership registration: no historical application or PRIMARY-profile backfill.
CREATE TABLE local_workflow_principals (
 principal_name varchar(200) PRIMARY KEY,
 tenant_key varchar(200) NOT NULL,
 applicant_profile_id bigint NOT NULL REFERENCES applicant_profiles(id),
 UNIQUE(principal_name,tenant_key,applicant_profile_id)
);
CREATE TABLE local_workflow_owners (
 application_id bigint PRIMARY KEY REFERENCES applications(id),
 tenant_key varchar(200) NOT NULL,
 applicant_profile_id bigint NOT NULL REFERENCES applicant_profiles(id),
 UNIQUE(application_id,tenant_key,applicant_profile_id)
);
-- A projection is an inert local view. It cannot be an execution contract or authorization.
CREATE TABLE local_workflow_projections (
 application_id bigint PRIMARY KEY REFERENCES applications(id),
 task_id bigint REFERENCES application_human_review_tasks(id),
 session_id bigint REFERENCES application_preparation_sessions(id),
 schema_version integer NOT NULL DEFAULT 1,
 canonical_version varchar(64) NOT NULL,
 projection_json text NOT NULL,
 version_number bigint NOT NULL DEFAULT 1,
 updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE local_workflow_recovery_attempts (
 id uuid PRIMARY KEY,
 application_id bigint NOT NULL,
 tenant_key varchar(200) NOT NULL,
 applicant_profile_id bigint NOT NULL,
 failure_fingerprint varchar(64) NOT NULL UNIQUE CHECK(failure_fingerprint ~ '^[0-9a-f]{64}$'),
 classification varchar(80) NOT NULL,
 recovery_class char(1) NOT NULL CHECK(recovery_class IN ('A','B','C')),
 failed_invariant varchar(100) NOT NULL,
 strategy varchar(80) NOT NULL,
 strategy_version integer NOT NULL,
 before_version varchar(64) NOT NULL,
 after_version varchar(64),
 outcome varchar(40) NOT NULL CHECK(outcome IN ('CLAIMED','VERIFIED','STOPPED','FAILED','CRASH_INTERRUPTED')),
 verification_result varchar(100) NOT NULL,
 escalation_required boolean NOT NULL,
 duration_ms bigint NOT NULL DEFAULT 0,
 created_at timestamptz NOT NULL DEFAULT now(),
 completed_at timestamptz,
 FOREIGN KEY(application_id,tenant_key,applicant_profile_id) REFERENCES local_workflow_owners(application_id,tenant_key,applicant_profile_id)
);
CREATE INDEX ix_local_recovery_frequency ON local_workflow_recovery_attempts(application_id,created_at);
