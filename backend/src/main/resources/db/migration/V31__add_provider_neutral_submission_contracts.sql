ALTER TABLE material_upload_provider_verifications
    ADD COLUMN upload_handle_created BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN file_value_attached BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE submission_authorizations (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id),
    session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
    snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
    snapshot_fingerprint VARCHAR(64) NOT NULL,
    preparation_approval_id BIGINT NOT NULL REFERENCES preparation_approvals(id),
    execution_authorization_id BIGINT NOT NULL REFERENCES preparation_execution_authorizations(id),
    approved_field_plan_id BIGINT NOT NULL REFERENCES approved_field_plans(id),
    approved_plan_hash VARCHAR(64) NOT NULL,
    form_target_id BIGINT NOT NULL REFERENCES application_form_targets(id),
    form_normalized_url VARCHAR(1000) NOT NULL,
    form_external_key VARCHAR(500) NOT NULL,
    provider VARCHAR(30) NOT NULL,
    capability VARCHAR(40) NOT NULL,
    provider_action_identity VARCHAR(200) NOT NULL,
    maximum_submission_interactions INTEGER NOT NULL,
    submission_authorized BOOLEAN NOT NULL,
    field_preparation_authorized BOOLEAN NOT NULL,
    material_upload_authorized BOOLEAN NOT NULL,
    contextual_answer_authorized BOOLEAN NOT NULL,
    authorization_source VARCHAR(20) NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    consumed_at TIMESTAMPTZ,
    CONSTRAINT ck_submission_auth_fingerprint CHECK (snapshot_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_submission_auth_plan_hash CHECK (approved_plan_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_submission_auth_provider CHECK (char_length(trim(provider)) BETWEEN 1 AND 30),
    CONSTRAINT ck_submission_auth_capability CHECK (capability = 'FINAL_SUBMISSION'),
    CONSTRAINT ck_submission_auth_interactions CHECK (maximum_submission_interactions = 1),
    CONSTRAINT ck_submission_auth_permissions CHECK (submission_authorized AND NOT field_preparation_authorized
      AND NOT material_upload_authorized AND NOT contextual_answer_authorized),
    CONSTRAINT ck_submission_auth_expiry CHECK (expires_at > issued_at)
);
CREATE INDEX ix_submission_authorization_session_issued
    ON submission_authorizations(session_id, issued_at DESC, id DESC);

CREATE TABLE submission_attempt_results (
    id BIGSERIAL PRIMARY KEY,
    authorization_id BIGINT NOT NULL UNIQUE REFERENCES submission_authorizations(id),
    application_id BIGINT NOT NULL REFERENCES applications(id),
    session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
    snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
    provider VARCHAR(30) NOT NULL,
    provider_action_identity VARCHAR(200) NOT NULL,
    status VARCHAR(70) NOT NULL,
    interaction_count INTEGER NOT NULL,
    safe_message VARCHAR(500),
    occurred_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_submission_result_provider CHECK (char_length(trim(provider)) BETWEEN 1 AND 30),
    CONSTRAINT ck_submission_result_status CHECK (status IN
      ('SUBMISSION_INTERACTION_COMPLETED_PENDING_VERIFICATION','SUBMISSION_REFUSED_BEFORE_INTERACTION',
       'SUBMISSION_PROVIDER_REJECTED','SUBMISSION_VERIFIED')),
    CONSTRAINT ck_submission_result_interactions CHECK (interaction_count BETWEEN 0 AND 1)
);

CREATE TABLE submission_provider_verifications (
    id BIGSERIAL PRIMARY KEY,
    submission_result_id BIGINT NOT NULL UNIQUE REFERENCES submission_attempt_results(id),
    authorization_id BIGINT NOT NULL REFERENCES submission_authorizations(id),
    application_id BIGINT NOT NULL REFERENCES applications(id),
    session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
    snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
    provider VARCHAR(30) NOT NULL,
    verification_key VARCHAR(64) NOT NULL UNIQUE,
    outcome VARCHAR(30) NOT NULL,
    provider_submission_reference_hash VARCHAR(64),
    confirmation_state_present BOOLEAN NOT NULL,
    observed_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_submission_verification_provider CHECK (char_length(trim(provider)) BETWEEN 1 AND 30),
    CONSTRAINT ck_submission_verification_key CHECK (verification_key ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_submission_verification_reference CHECK
      (provider_submission_reference_hash IS NULL OR provider_submission_reference_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_submission_verification_outcome CHECK
      (outcome IN ('ACCEPTED','REJECTED','PROCESSING_TIMEOUT','INDETERMINATE'))
);
