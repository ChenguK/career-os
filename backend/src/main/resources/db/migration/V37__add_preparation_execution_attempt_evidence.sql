ALTER TABLE preparation_execution_authorizations
    ADD COLUMN legacy_execution_evidence BOOLEAN NOT NULL DEFAULT FALSE;

-- Pre-V37 authorizations have no trustworthy worker/provider boundary evidence.
UPDATE preparation_execution_authorizations
SET legacy_execution_evidence = TRUE;

CREATE TABLE preparation_execution_attempts (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id),
    session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
    snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
    preparation_approval_id BIGINT NOT NULL REFERENCES preparation_approvals(id),
    execution_authorization_id BIGINT NOT NULL UNIQUE REFERENCES preparation_execution_authorizations(id),
    field_plan_id BIGINT NOT NULL REFERENCES approved_field_plans(id),
    plan_hash VARCHAR(64) NOT NULL,
    started_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_preparation_execution_attempt_hash CHECK (plan_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE preparation_execution_attempt_events (
    id BIGSERIAL PRIMARY KEY,
    attempt_id BIGINT NOT NULL REFERENCES preparation_execution_attempts(id),
    event_type VARCHAR(40) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    safe_failure_classification VARCHAR(80),
    CONSTRAINT ck_preparation_execution_attempt_event_type CHECK (event_type IN (
        'PROVIDER_INTERACTION_STARTED',
        'COMPLETED',
        'FAILED_BEFORE_PROVIDER',
        'FAILED_AFTER_PROVIDER'
    )),
    CONSTRAINT ck_preparation_execution_attempt_failure CHECK (
        (event_type IN ('FAILED_BEFORE_PROVIDER', 'FAILED_AFTER_PROVIDER') AND safe_failure_classification IS NOT NULL)
        OR (event_type NOT IN ('FAILED_BEFORE_PROVIDER', 'FAILED_AFTER_PROVIDER') AND safe_failure_classification IS NULL)
    )
);

CREATE UNIQUE INDEX ux_preparation_execution_attempt_provider_start
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'PROVIDER_INTERACTION_STARTED';

CREATE UNIQUE INDEX ux_preparation_execution_attempt_terminal
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type IN ('COMPLETED', 'FAILED_BEFORE_PROVIDER', 'FAILED_AFTER_PROVIDER');

CREATE INDEX ix_preparation_execution_attempt_event_time
    ON preparation_execution_attempt_events(attempt_id, occurred_at, id);
