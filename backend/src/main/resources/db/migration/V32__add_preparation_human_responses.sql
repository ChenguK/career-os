CREATE TABLE preparation_human_responses (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id),
    session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
    snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
    snapshot_fingerprint VARCHAR(64) NOT NULL,
    requirement_identity VARCHAR(500) NOT NULL,
    requirement_classification VARCHAR(40) NOT NULL,
    expected_answer_type VARCHAR(30) NOT NULL,
    answer_scope VARCHAR(40) NOT NULL,
    answer_value TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    user_confirmed BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    approved_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    CONSTRAINT ck_preparation_human_response_status
        CHECK (status IN ('DRAFT', 'APPROVED', 'REVOKED')),
    CONSTRAINT ck_preparation_human_response_scope
        CHECK (answer_scope IN ('APPLICATION_ONLY', 'REUSABLE_WITH_EXPLICIT_APPROVAL'))
);

CREATE INDEX idx_preparation_human_response_lineage
    ON preparation_human_responses(application_id, session_id, snapshot_id, requirement_identity, id DESC);
