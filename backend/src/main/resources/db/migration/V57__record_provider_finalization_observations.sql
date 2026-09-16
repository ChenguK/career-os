CREATE TABLE provider_finalization_observations (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id),
    supervised_browser_session_id BIGINT NOT NULL REFERENCES supervised_browser_sessions(id),
    preparation_session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
    provider VARCHAR(32) NOT NULL,
    provider_action_identity VARCHAR(160) NOT NULL,
    classification VARCHAR(48) NOT NULL,
    control_count INTEGER NOT NULL CHECK (control_count >= 0),
    visible BOOLEAN NOT NULL,
    enabled BOOLEAN NOT NULL,
    native_form_valid BOOLEAN,
    invalid_required_control_count INTEGER NOT NULL CHECK (invalid_required_control_count >= 0),
    blocker_count INTEGER NOT NULL CHECK (blocker_count >= 0),
    challenge_present BOOLEAN NOT NULL,
    pending_provider_state BOOLEAN NOT NULL,
    invalid_control_ids_json JSONB NOT NULL,
    observed_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_finalization_classification CHECK (classification IN
      ('READY','MISSING','AMBIGUOUS','HIDDEN','DISABLED_PROVIDER_VALIDATION','CHALLENGE_BLOCKED',
       'PENDING_PROVIDER_STATE','DISABLED_NO_BLOCKER','NOT_INTERACTABLE','UNSUPPORTED'))
);
CREATE INDEX idx_finalization_observations_application ON provider_finalization_observations(application_id, id DESC);
CREATE INDEX idx_finalization_observations_session ON provider_finalization_observations(supervised_browser_session_id, id DESC);
