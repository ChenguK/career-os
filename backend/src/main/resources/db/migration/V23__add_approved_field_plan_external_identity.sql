ALTER TABLE approved_field_plan_items
    ADD COLUMN external_id VARCHAR(200);

ALTER TABLE approved_field_plan_items
    ADD CONSTRAINT ck_approved_field_plan_item_external_identity
    CHECK (value_source <> 'PREPARATION_APPROVAL'
        OR (external_id IS NOT NULL AND btrim(external_id) <> ''));
