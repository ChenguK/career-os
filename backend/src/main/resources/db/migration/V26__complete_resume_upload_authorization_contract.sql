ALTER TABLE material_upload_authorizations
    ADD COLUMN approval_version INTEGER,
    ADD COLUMN approved_plan_hash VARCHAR(64),
    ADD COLUMN execution_authorization_id BIGINT REFERENCES preparation_execution_authorizations(id),
    ADD COLUMN approved_field_plan_id BIGINT REFERENCES approved_field_plans(id),
    ADD COLUMN form_normalized_url VARCHAR(1000),
    ADD COLUMN form_external_key VARCHAR(500),
    ADD COLUMN expected_control_type VARCHAR(20),
    ADD COLUMN material_updated_at TIMESTAMPTZ;

UPDATE material_upload_authorizations AS mua
SET approval_version = approval.version_number,
    approved_plan_hash = approval.plan_hash,
    execution_authorization_id = execution.id,
    approved_field_plan_id = plan.id,
    form_normalized_url = target.normalized_form_url,
    form_external_key = target.external_form_key,
    expected_control_type = 'FILE',
    material_updated_at = material.updated_at
FROM preparation_approvals approval,
     application_form_targets target,
     career_materials material,
     preparation_execution_authorizations execution,
     approved_field_plans plan
WHERE approval.id = mua.preparation_approval_id
  AND target.id = mua.form_target_id
  AND material.id = mua.career_material_id
  AND execution.session_id = mua.session_id
  AND execution.result = 'AUTHORIZED'
  AND plan.session_id = mua.session_id;

ALTER TABLE material_upload_authorizations
    ALTER COLUMN approval_version SET NOT NULL,
    ALTER COLUMN approved_plan_hash SET NOT NULL,
    ALTER COLUMN execution_authorization_id SET NOT NULL,
    ALTER COLUMN approved_field_plan_id SET NOT NULL,
    ALTER COLUMN form_normalized_url SET NOT NULL,
    ALTER COLUMN form_external_key SET NOT NULL,
    ALTER COLUMN expected_control_type SET NOT NULL,
    ALTER COLUMN material_updated_at SET NOT NULL,
    ADD CONSTRAINT ck_material_upload_plan_hash CHECK (approved_plan_hash ~ '^[0-9a-f]{64}$'),
    ADD CONSTRAINT ck_material_upload_provider CHECK (provider = 'ASHBY'),
    ADD CONSTRAINT ck_material_upload_control_type CHECK (expected_control_type = 'FILE');

CREATE INDEX ix_material_upload_session_issued
    ON material_upload_authorizations(session_id, issued_at DESC, id DESC);
