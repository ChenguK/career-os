ALTER TABLE preparation_execution_attempt_events
    ADD COLUMN execution_stage varchar(50),
    ADD COLUMN sanitized_error_code varchar(80);

ALTER TABLE preparation_execution_attempt_events
    DROP CONSTRAINT ck_preparation_execution_attempt_event_type,
    DROP CONSTRAINT ck_preparation_execution_attempt_failure;

ALTER TABLE preparation_execution_attempt_events
    ADD CONSTRAINT ck_preparation_execution_attempt_event_type CHECK (event_type IN (
        'EXECUTION_STARTED', 'LOCAL_STAGE_ENTERED', 'LOCAL_STAGE_FAILED',
        'BROWSER_STARTED', 'PROVIDER_CONTACT_STARTED', 'PROVIDER_MUTATION_STARTED',
        'FIELD_INTERACTION_STARTED', 'PROVIDER_INTERACTION_STARTED',
        'COMPLETED', 'FAILED_LOCAL', 'FAILED_AFTER_CONTACT', 'FAILED_AFTER_MUTATION',
        'FAILED_BEFORE_PROVIDER', 'FAILED_AFTER_PROVIDER'
    )),
    ADD CONSTRAINT ck_preparation_execution_attempt_failure CHECK (
        (event_type IN (
            'FAILED_LOCAL', 'FAILED_AFTER_CONTACT', 'FAILED_AFTER_MUTATION',
            'FAILED_BEFORE_PROVIDER', 'FAILED_AFTER_PROVIDER'
        ) AND safe_failure_classification IS NOT NULL)
        OR (event_type NOT IN (
            'FAILED_LOCAL', 'FAILED_AFTER_CONTACT', 'FAILED_AFTER_MUTATION',
            'FAILED_BEFORE_PROVIDER', 'FAILED_AFTER_PROVIDER'
        ) AND safe_failure_classification IS NULL)
    ),
    ADD CONSTRAINT ck_preparation_execution_local_stage CHECK (
        (event_type IN ('LOCAL_STAGE_ENTERED', 'LOCAL_STAGE_FAILED') AND execution_stage IS NOT NULL)
        OR (event_type NOT IN ('LOCAL_STAGE_ENTERED', 'LOCAL_STAGE_FAILED') AND execution_stage IS NULL)
    ),
    ADD CONSTRAINT ck_preparation_execution_sanitized_error CHECK (
        (event_type = 'LOCAL_STAGE_FAILED' AND sanitized_error_code IS NOT NULL)
        OR (event_type <> 'LOCAL_STAGE_FAILED' AND sanitized_error_code IS NULL)
    );

CREATE UNIQUE INDEX ux_preparation_execution_local_stage_entered
    ON preparation_execution_attempt_events(attempt_id, execution_stage)
    WHERE event_type = 'LOCAL_STAGE_ENTERED';

CREATE UNIQUE INDEX ux_preparation_execution_local_stage_failed
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'LOCAL_STAGE_FAILED';

COMMENT ON COLUMN preparation_execution_attempt_events.execution_stage IS
    'Bounded provider-neutral local orchestration stage; never provider payload or applicant data.';
COMMENT ON COLUMN preparation_execution_attempt_events.sanitized_error_code IS
    'Allowlisted diagnostic code only; never raw exception text.';
