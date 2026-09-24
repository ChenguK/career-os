ALTER TABLE preparation_execution_attempt_events
    DROP CONSTRAINT ck_preparation_execution_attempt_event_type,
    DROP CONSTRAINT ck_preparation_execution_attempt_failure;

ALTER TABLE preparation_execution_attempt_events
    ADD CONSTRAINT ck_preparation_execution_attempt_event_type CHECK (event_type IN (
        'EXECUTION_STARTED',
        'BROWSER_STARTED',
        'PROVIDER_CONTACT_STARTED',
        'PROVIDER_MUTATION_STARTED',
        'FIELD_INTERACTION_STARTED',
        'PROVIDER_INTERACTION_STARTED',
        'COMPLETED',
        'FAILED_LOCAL',
        'FAILED_AFTER_CONTACT',
        'FAILED_AFTER_MUTATION',
        'FAILED_BEFORE_PROVIDER',
        'FAILED_AFTER_PROVIDER'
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
    );

CREATE UNIQUE INDEX ux_preparation_execution_attempt_execution_start
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'EXECUTION_STARTED';

CREATE UNIQUE INDEX ux_preparation_execution_attempt_browser_start
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'BROWSER_STARTED';

CREATE UNIQUE INDEX ux_preparation_execution_attempt_provider_contact
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'PROVIDER_CONTACT_STARTED';

CREATE UNIQUE INDEX ux_preparation_execution_attempt_provider_mutation
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'PROVIDER_MUTATION_STARTED';

CREATE UNIQUE INDEX ux_preparation_execution_attempt_field_interaction
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'FIELD_INTERACTION_STARTED';

DROP INDEX ux_preparation_execution_attempt_terminal;
CREATE UNIQUE INDEX ux_preparation_execution_attempt_terminal
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type IN (
        'COMPLETED', 'FAILED_LOCAL', 'FAILED_AFTER_CONTACT', 'FAILED_AFTER_MUTATION',
        'FAILED_BEFORE_PROVIDER', 'FAILED_AFTER_PROVIDER'
    );

COMMENT ON COLUMN preparation_execution_attempt_events.event_type IS
    'Append-only execution evidence. PROVIDER_INTERACTION_STARTED and old FAILED_* values are historical legacy semantics.';
