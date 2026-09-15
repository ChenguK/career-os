ALTER TABLE approved_field_plan_items
    ALTER COLUMN canonical_key DROP NOT NULL;

ALTER TABLE text_restoration_authorization_items
    ALTER COLUMN canonical_key DROP NOT NULL;

ALTER TABLE text_restoration_results
    ALTER COLUMN canonical_key DROP NOT NULL;
