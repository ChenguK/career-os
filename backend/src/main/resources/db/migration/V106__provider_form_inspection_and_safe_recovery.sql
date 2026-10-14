-- Observation authority is distinct from every application-changing capability.
CREATE TABLE provider_form_inspections (
 id UUID PRIMARY KEY,
 application_id BIGINT NOT NULL REFERENCES applications(id),
 provider_upload_operation_id UUID NOT NULL REFERENCES provider_upload_operations(id),
 preparation_approval_id BIGINT NOT NULL REFERENCES preparation_approvals(id),
 preparation_session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
 snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
 request_key UUID NOT NULL,
 scope_hash VARCHAR(64) NOT NULL CHECK(scope_hash ~ '^[0-9a-f]{64}$'),
 contract_json TEXT NOT NULL,
 claim_token_hash VARCHAR(64) NOT NULL CHECK(claim_token_hash ~ '^[0-9a-f]{64}$'),
 state VARCHAR(40) NOT NULL CHECK(state IN ('AUTHORIZED','DISPATCHED','RUNNING','COMPATIBLE','CHANGES_REQUIRED','BLOCKED','FAILED','ADOPTED')),
 authorization_source VARCHAR(20) NOT NULL DEFAULT 'USER' CHECK(authorization_source='USER'),
 execution_authorized BOOLEAN NOT NULL DEFAULT false CHECK(NOT execution_authorized),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 expires_at TIMESTAMPTZ NOT NULL,
 claimed_at TIMESTAMPTZ,
 completed_at TIMESTAMPTZ,
 observation_json TEXT,
 result_hash VARCHAR(64),
 safe_message TEXT NOT NULL,
 adopted_snapshot_id BIGINT REFERENCES form_observation_snapshots(id),
 UNIQUE(application_id,request_key)
);
CREATE UNIQUE INDEX uq_provider_form_inspection_active ON provider_form_inspections(application_id)
 WHERE state IN ('AUTHORIZED','DISPATCHED','RUNNING');
CREATE TABLE provider_form_inspection_events (
 id BIGSERIAL PRIMARY KEY,
 inspection_id UUID NOT NULL REFERENCES provider_form_inspections(id),
 state VARCHAR(40) NOT NULL,
 occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE provider_form_diagnostics (
 id BIGSERIAL PRIMARY KEY,
 application_id BIGINT NOT NULL REFERENCES applications(id),
 provider_upload_operation_id UUID NOT NULL REFERENCES provider_upload_operations(id),
 preparation_session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
 preparation_attempt_id BIGINT REFERENCES preparation_execution_attempts(id),
 inspection_id UUID REFERENCES provider_form_inspections(id),
 diagnostic_key VARCHAR(64) NOT NULL UNIQUE CHECK(diagnostic_key ~ '^[0-9a-f]{64}$'),
 diagnostic_json TEXT NOT NULL,
 recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 CHECK(preparation_attempt_id IS NOT NULL OR inspection_id IS NOT NULL)
);
CREATE TABLE provider_execution_safety_declarations (
 operation_id UUID PRIMARY KEY REFERENCES provider_upload_operations(id),
 attempt_id BIGINT NOT NULL UNIQUE REFERENCES preparation_execution_attempts(id),
 protocol_version VARCHAR(60) NOT NULL CHECK(protocol_version='NON_APPLICATION_CHANGING_OBSERVATION_V1'),
 declared_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE provider_upload_recovery_resolutions (
 operation_id UUID PRIMARY KEY REFERENCES provider_upload_operations(id),
 inspection_id UUID REFERENCES provider_form_inspections(id),
 original_state VARCHAR(40) NOT NULL,
 original_scope_hash VARCHAR(64) NOT NULL,
 original_failure_classification VARCHAR(80) NOT NULL,
 classification VARCHAR(80) NOT NULL CHECK(classification='VERIFIED_BEFORE_APPLICATION_CHANGE'),
 evidence_json TEXT NOT NULL,
 acknowledgment_source VARCHAR(20) NOT NULL DEFAULT 'USER' CHECK(acknowledgment_source='USER'),
 acknowledged_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
ALTER TABLE provider_upload_operations DROP CONSTRAINT ck_provider_upload_state;
ALTER TABLE provider_upload_operations ADD CONSTRAINT ck_provider_upload_state
 CHECK(state IN ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED','CONFIRMED','FAILED','INDETERMINATE','RECONCILED_NO_APPLICATION_CHANGE'));
ALTER TABLE application_execution_operations DROP CONSTRAINT application_execution_operations_state_check;
ALTER TABLE application_execution_operations ADD CONSTRAINT application_execution_operations_state_check
 CHECK(state IN ('AUTHORIZED','PREPARING','FORM_INSPECTED','RESTORING_ANSWERS','UPLOADING_DOCUMENTS','UPLOADS_VERIFIED','FINAL_FORM_VALIDATED','SUBMISSION_INITIATED','CONFIRMED','FAILED','INDETERMINATE','CHANGES_REQUIRED','REVOKED','RECONCILED_NO_APPLICATION_CHANGE'));
DROP INDEX uq_application_execution_active;
CREATE UNIQUE INDEX uq_application_execution_active ON application_execution_operations(application_id)
 WHERE state NOT IN ('CONFIRMED','FAILED','CHANGES_REQUIRED','REVOKED','RECONCILED_NO_APPLICATION_CHANGE');
