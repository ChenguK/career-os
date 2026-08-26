CREATE TABLE preparation_manual_review_completions (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id),
    session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
    snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
    snapshot_fingerprint VARCHAR(64) NOT NULL,
    preparation_approval_id BIGINT NOT NULL REFERENCES preparation_approvals(id),
    preparation_review_id BIGINT NOT NULL REFERENCES preparation_reviews(id),
    user_confirmed BOOLEAN NOT NULL,
    completed_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ux_preparation_manual_review_session UNIQUE (session_id),
    CONSTRAINT ck_preparation_manual_review_confirmed CHECK (user_confirmed)
);
