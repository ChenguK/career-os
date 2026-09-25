ALTER TABLE preparation_execution_attempt_events
    DROP CONSTRAINT ck_preparation_execution_attempt_event_type;

ALTER TABLE preparation_execution_attempt_events
    ADD CONSTRAINT ck_preparation_execution_attempt_event_type CHECK (event_type IN (
        'EXECUTION_STARTED', 'LOCAL_STAGE_ENTERED', 'LOCAL_STAGE_FAILED',
        'BROWSER_STARTED', 'PROVIDER_CONTACT_STARTED', 'PROVIDER_MUTATION_STARTED',
        'FIELD_INTERACTION_STARTED', 'FIELD_PREPARATION_COMPLETED',
        'MATERIAL_INTERACTION_STARTED', 'MATERIAL_INTERACTION_COMPLETED',
        'PROVIDER_VERIFICATION_COMPLETED', 'PROVIDER_INTERACTION_STARTED',
        'COMPLETED', 'FAILED_LOCAL', 'FAILED_AFTER_CONTACT', 'FAILED_AFTER_MUTATION',
        'FAILED_BEFORE_PROVIDER', 'FAILED_AFTER_PROVIDER'
    ));

CREATE UNIQUE INDEX ux_preparation_execution_field_completed
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'FIELD_PREPARATION_COMPLETED';

CREATE UNIQUE INDEX ux_preparation_execution_material_started
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'MATERIAL_INTERACTION_STARTED';

CREATE UNIQUE INDEX ux_preparation_execution_material_completed
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'MATERIAL_INTERACTION_COMPLETED';

CREATE UNIQUE INDEX ux_preparation_execution_verification_completed
    ON preparation_execution_attempt_events(attempt_id)
    WHERE event_type = 'PROVIDER_VERIFICATION_COMPLETED';

COMMENT ON COLUMN preparation_execution_attempt_events.event_type IS
    'Append-only end-to-end preparation evidence. Phase-completion events are nonterminal; COMPLETED means the entire authorized workflow completed.';
