ALTER TABLE career_materials
    ADD COLUMN application_id BIGINT REFERENCES applications(id) ON DELETE CASCADE,
    ADD COLUMN artifact_scope VARCHAR(30) NOT NULL DEFAULT 'PROFILE',
    ADD COLUMN generation_version INTEGER,
    ADD COLUMN job_context_fingerprint VARCHAR(64),
    ADD COLUMN instructions_fingerprint VARCHAR(64),
    ADD COLUMN profile_fingerprint VARCHAR(64),
    ADD COLUMN resume_fingerprint VARCHAR(64),
    ADD COLUMN generated_text TEXT,
    ADD COLUMN deleted_at TIMESTAMPTZ,
    ADD COLUMN deletion_reason VARCHAR(80),
    ADD COLUMN cleanup_pending BOOLEAN NOT NULL DEFAULT FALSE;

CREATE UNIQUE INDEX uq_current_generated_cover_letter
    ON career_materials(application_id, material_type, job_context_fingerprint,
        instructions_fingerprint, profile_fingerprint, resume_fingerprint)
    WHERE artifact_scope = 'APPLICATION_GENERATED' AND active = TRUE;

CREATE INDEX ix_generated_materials_application
    ON career_materials(application_id, material_type, generation_version DESC, id DESC)
    WHERE artifact_scope = 'APPLICATION_GENERATED';

ALTER TABLE career_materials ADD CONSTRAINT ck_career_material_scope
    CHECK ((artifact_scope = 'PROFILE' AND application_id IS NULL)
        OR (artifact_scope = 'APPLICATION_GENERATED' AND application_id IS NOT NULL));

ALTER TABLE career_materials ADD CONSTRAINT ck_generated_material_lineage
    CHECK (artifact_scope <> 'APPLICATION_GENERATED' OR
        (material_type = 'COVER_LETTER' AND generation_version IS NOT NULL
         AND job_context_fingerprint IS NOT NULL AND instructions_fingerprint IS NOT NULL
         AND profile_fingerprint IS NOT NULL AND resume_fingerprint IS NOT NULL));
