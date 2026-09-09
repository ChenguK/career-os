ALTER TABLE preparation_approval_items DROP CONSTRAINT ck_frozen_material_digest;
ALTER TABLE preparation_approval_items ADD CONSTRAINT ck_frozen_material_digest
    CHECK (material_id IS NULL OR COALESCE(material_artifact_scope, 'PROFILE') <> 'APPLICATION_GENERATED'
        OR (material_sha256 IS NOT NULL AND material_original_filename IS NOT NULL));
