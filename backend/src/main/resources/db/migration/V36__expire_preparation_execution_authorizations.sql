DROP INDEX ux_preparation_execution_authorized_session;

ALTER TABLE preparation_execution_authorizations
    ADD COLUMN expires_at TIMESTAMPTZ,
    ADD COLUMN begun_at TIMESTAMPTZ,
    ADD COLUMN legacy_authorization BOOLEAN NOT NULL DEFAULT FALSE;

-- Historical rows remain readable evidence but are immediately non-executable.
UPDATE preparation_execution_authorizations
SET expires_at = occurred_at,
    legacy_authorization = TRUE;

ALTER TABLE preparation_execution_authorizations
    ALTER COLUMN expires_at SET NOT NULL,
    ADD CONSTRAINT ck_preparation_execution_expiry CHECK (
        (legacy_authorization AND expires_at = occurred_at)
        OR (NOT legacy_authorization AND expires_at > occurred_at)
    ),
    ADD CONSTRAINT ck_preparation_execution_begin CHECK (
        begun_at IS NULL OR (result = 'AUTHORIZED' AND begun_at >= occurred_at)
    );

CREATE INDEX ix_preparation_execution_session_time
    ON preparation_execution_authorizations(session_id, occurred_at DESC, id DESC);
