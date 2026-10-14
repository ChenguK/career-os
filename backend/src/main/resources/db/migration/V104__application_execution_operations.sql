CREATE TABLE application_execution_operations (
 id UUID PRIMARY KEY,
 application_id BIGINT NOT NULL REFERENCES applications(id),
 applicant_profile_id BIGINT NOT NULL REFERENCES applicant_profiles(id),
 preparation_approval_id BIGINT NOT NULL REFERENCES preparation_approvals(id),
 scope_hash VARCHAR(64) NOT NULL CHECK(scope_hash ~ '^[0-9a-f]{64}$'),
 scope_json TEXT NOT NULL,
 state VARCHAR(40) NOT NULL CHECK(state IN ('AUTHORIZED','PREPARING','FORM_INSPECTED','RESTORING_ANSWERS','UPLOADING_DOCUMENTS','UPLOADS_VERIFIED','FINAL_FORM_VALIDATED','SUBMISSION_INITIATED','CONFIRMED','FAILED','INDETERMINATE','CHANGES_REQUIRED','REVOKED')),
 restore_authorized BOOLEAN NOT NULL DEFAULT true CHECK(restore_authorized),
 upload_authorized BOOLEAN NOT NULL DEFAULT true CHECK(upload_authorized),
 submission_authorized BOOLEAN NOT NULL DEFAULT true CHECK(submission_authorized),
 authorization_source VARCHAR(20) NOT NULL DEFAULT 'USER' CHECK(authorization_source='USER'),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 expires_at TIMESTAMPTZ NOT NULL,
 revoked_at TIMESTAMPTZ,
 submission_initiated_at TIMESTAMPTZ,
 safe_message TEXT NOT NULL,
 UNIQUE(application_id,scope_hash)
);
CREATE UNIQUE INDEX uq_application_execution_active ON application_execution_operations(application_id)
 WHERE state NOT IN ('CONFIRMED','FAILED','CHANGES_REQUIRED','REVOKED');
CREATE TABLE application_execution_events (
 id BIGSERIAL PRIMARY KEY,
 operation_id UUID NOT NULL REFERENCES application_execution_operations(id),
 stage VARCHAR(40) NOT NULL,
 safe_message TEXT NOT NULL,
 occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
ALTER TABLE provider_upload_operations ADD COLUMN application_execution_operation_id UUID UNIQUE REFERENCES application_execution_operations(id);
ALTER TABLE submission_authorizations ADD COLUMN application_execution_operation_id UUID UNIQUE REFERENCES application_execution_operations(id);
CREATE TABLE provider_upload_operation_reconciliations (
 operation_id UUID PRIMARY KEY REFERENCES provider_upload_operations(id),
 classification VARCHAR(80) NOT NULL,
 evidence_json TEXT NOT NULL,
 reconciled_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
