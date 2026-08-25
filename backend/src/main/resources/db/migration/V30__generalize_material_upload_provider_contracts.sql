-- Preserve historical Ashby rows while allowing provider-neutral material upload
-- contracts. Provider-specific host/control validation now lives in provider policy.
ALTER TABLE material_upload_authorizations
    DROP CONSTRAINT ck_material_upload_operation,
    DROP CONSTRAINT ck_material_upload_provider;
ALTER TABLE material_upload_authorizations
    ADD CONSTRAINT ck_material_upload_operation
    CHECK (operation IN ('RESUME_UPLOAD_ONLY', 'SINGLE_FILE_UPLOAD')),
    ADD CONSTRAINT ck_material_upload_provider
    CHECK (char_length(trim(provider)) BETWEEN 1 AND 30);

ALTER TABLE material_upload_results
    DROP CONSTRAINT ck_material_upload_result_provider;
ALTER TABLE material_upload_results
    ADD CONSTRAINT ck_material_upload_result_provider
    CHECK (char_length(trim(provider)) BETWEEN 1 AND 30);

ALTER TABLE material_upload_provider_verifications
    DROP CONSTRAINT ck_material_upload_provider_verification_provider,
    DROP CONSTRAINT ck_material_upload_provider_verification_external;
ALTER TABLE material_upload_provider_verifications
    ADD CONSTRAINT ck_material_upload_provider_verification_provider
    CHECK (char_length(trim(provider)) BETWEEN 1 AND 30),
    ADD CONSTRAINT ck_material_upload_provider_verification_external
    CHECK (char_length(trim(external_id)) BETWEEN 1 AND 200);

ALTER TABLE material_upload_trigger_diagnostics
    DROP CONSTRAINT ck_material_upload_trigger_diagnostic_provider,
    DROP CONSTRAINT ck_material_upload_trigger_diagnostic_external;
ALTER TABLE material_upload_trigger_diagnostics
    ADD CONSTRAINT ck_material_upload_trigger_diagnostic_provider
    CHECK (char_length(trim(provider)) BETWEEN 1 AND 30),
    ADD CONSTRAINT ck_material_upload_trigger_diagnostic_external
    CHECK (char_length(trim(external_id)) BETWEEN 1 AND 200);

ALTER TABLE material_upload_mutation_candidates
    DROP CONSTRAINT ck_material_upload_mutation_candidate_host;
ALTER TABLE material_upload_mutation_candidates
    ADD CONSTRAINT ck_material_upload_mutation_candidate_host
    CHECK (char_length(sanitized_host) BETWEEN 3 AND 100
       AND sanitized_host ~ '^[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?$'
       AND sanitized_host LIKE '%.%');

ALTER TABLE material_upload_trigger_events
    DROP CONSTRAINT ck_material_upload_trigger_event_type;
ALTER TABLE material_upload_trigger_events
    ADD CONSTRAINT ck_material_upload_trigger_event_type CHECK (event_type IN
      ('BEFORE_FILE_INTERACTION','INPUT_EVENT','CHANGE_EVENT','SET_INPUT_FILES_RESOLVED',
       'ORIGINAL_CONTROL_DISCONNECTED','EXACT_CONTROL_REPLACED','CLASSIFIED_UPLOAD_REQUEST_STARTED',
       'UNCLASSIFIED_ASHBY_MUTATION_STARTED','UNCLASSIFIED_PROVIDER_MUTATION_STARTED',
       'REQUEST_COMPLETED','REQUEST_FAILED','OBSERVATION_ENDED'));
