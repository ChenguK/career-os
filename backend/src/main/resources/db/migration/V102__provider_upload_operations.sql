-- Coordinates consent and dispatch; individual file authority/results remain in their existing ledgers.
CREATE TABLE provider_upload_operations (
 id UUID PRIMARY KEY,
 application_id BIGINT NOT NULL REFERENCES applications(id),
 preparation_approval_id BIGINT NOT NULL REFERENCES preparation_approvals(id),
 scope_hash VARCHAR(64) NOT NULL CHECK (scope_hash ~ '^[0-9a-f]{64}$'),
 scope_json TEXT NOT NULL,
 permitted_operation VARCHAR(60) NOT NULL DEFAULT 'UPLOAD_WITH_APPROVED_ANSWER_RESTORATION' CHECK(permitted_operation='UPLOAD_WITH_APPROVED_ANSWER_RESTORATION'),
 authorization_source VARCHAR(20) NOT NULL DEFAULT 'USER' CHECK(authorization_source='USER'),
 restore_approved_answers_authorized BOOLEAN NOT NULL DEFAULT true CHECK(restore_approved_answers_authorized),
 upload_authorized BOOLEAN NOT NULL DEFAULT true CHECK(upload_authorized),
 submission_authorized BOOLEAN NOT NULL DEFAULT false CHECK(NOT submission_authorized),
 state VARCHAR(40) NOT NULL,
 execution_authorization_id BIGINT REFERENCES preparation_execution_authorizations(id),
 approved_field_plan_id BIGINT REFERENCES approved_field_plans(id),
 created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
 expires_at TIMESTAMPTZ NOT NULL,
 worker_acknowledged_at TIMESTAMPTZ,
 safe_message TEXT NOT NULL,
 CONSTRAINT uq_provider_upload_scope UNIQUE(application_id,scope_hash),
 CONSTRAINT ck_provider_upload_state CHECK(state IN ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED','CONFIRMED','FAILED','INDETERMINATE'))
);
ALTER TABLE material_upload_authorizations ADD COLUMN provider_upload_operation_id UUID REFERENCES provider_upload_operations(id);
CREATE INDEX ix_provider_upload_application ON provider_upload_operations(application_id,created_at DESC);
