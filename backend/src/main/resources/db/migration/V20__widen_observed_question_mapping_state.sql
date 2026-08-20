ALTER TABLE observed_question_mappings
    ALTER COLUMN mapping_state TYPE VARCHAR(40);

ALTER TABLE observed_question_mapping_history
    ALTER COLUMN event_type TYPE VARCHAR(40);
