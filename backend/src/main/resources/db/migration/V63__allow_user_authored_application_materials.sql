ALTER TABLE career_materials DROP CONSTRAINT ck_career_material_scope;

ALTER TABLE career_materials ADD CONSTRAINT ck_career_material_scope
    CHECK ((artifact_scope = 'PROFILE' AND application_id IS NULL)
        OR (artifact_scope IN ('APPLICATION_GENERATED', 'APPLICATION_USER')
            AND application_id IS NOT NULL));

ALTER TABLE career_materials ADD CONSTRAINT ck_user_application_material_lineage
    CHECK (artifact_scope <> 'APPLICATION_USER' OR
        (material_type = 'COVER_LETTER'
         AND mime_type = 'application/pdf'
         AND content_sha256 IS NOT NULL
         AND generation_lineage_json IS NOT NULL));

CREATE INDEX ix_user_application_materials
    ON career_materials(application_id, material_type, id DESC)
    WHERE artifact_scope = 'APPLICATION_USER';
