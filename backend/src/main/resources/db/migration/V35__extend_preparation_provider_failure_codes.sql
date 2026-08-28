ALTER TABLE preparation_session_events
    DROP CONSTRAINT ck_preparation_event_provider_failure_code;

ALTER TABLE preparation_session_events
    ADD CONSTRAINT ck_preparation_event_provider_failure_code
    CHECK (
        provider_failure_code IS NULL OR provider_failure_code IN (
            'ASHBY_FORM_ENTRY_NOT_FOUND',
            'ASHBY_FORM_NOT_OPENED',
            'ASHBY_APPLICATION_ROOT_NOT_FOUND',
            'ASHBY_STABLE_FIELD_ID_MISSING',
            'ASHBY_SEARCHABLE_SELECT_IDENTITY_MISSING',
            'ASHBY_SEARCHABLE_SELECT_IDENTITY_AMBIGUOUS',
            'ASHBY_UNSUPPORTED_LAYOUT',
            'ASHBY_OBSERVATION_PERSIST_FAILED'
        )
    );
