ALTER TABLE legacy_preparation_execution_reconciliations
    DROP CONSTRAINT ck_legacy_preparation_reconciliation_classification;

ALTER TABLE legacy_preparation_execution_reconciliations
    ADD CONSTRAINT ck_legacy_preparation_reconciliation_classification CHECK
        (classification IN (
            'LEGACY_EXECUTION_ABANDONED_UNCERTAIN',
            'TERMINAL_FIELD_ONLY_EXECUTION_ABANDONED_UNCERTAIN'
        ));
