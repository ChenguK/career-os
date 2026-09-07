UPDATE observed_options
SET external_option_id = option_value
WHERE external_option_id IS NULL;

UPDATE application_question_options
SET external_option_id = option_value
WHERE external_option_id IS NULL;

ALTER TABLE observed_options
    ALTER COLUMN external_option_id SET NOT NULL;

ALTER TABLE application_question_options
    ALTER COLUMN external_option_id SET NOT NULL;

ALTER TABLE observed_options
    DROP CONSTRAINT observed_options_observed_question_id_option_value_key;

ALTER TABLE application_question_options
    DROP CONSTRAINT application_question_options_application_question_id_option_key;

ALTER TABLE observed_options
    ADD CONSTRAINT uq_observed_options_question_external_id
    UNIQUE (observed_question_id, external_option_id);

ALTER TABLE application_question_options
    ADD CONSTRAINT uq_application_question_options_question_external_id
    UNIQUE (application_question_id, external_option_id);

