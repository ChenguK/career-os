CREATE TABLE writing_contents (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id) ON DELETE CASCADE,
    human_review_task_id BIGINT REFERENCES application_human_review_tasks(id),
    requirement_id VARCHAR(500) NOT NULL,
    title VARCHAR(500) NOT NULL,
    employer_instruction TEXT NOT NULL,
    ai_policy VARCHAR(30) NOT NULL,
    request_type VARCHAR(40) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_writing_content_requirement UNIQUE(application_id, requirement_id),
    CONSTRAINT ck_writing_ai_policy CHECK (ai_policy IN ('AI_ALLOWED','AI_PROHIBITED','AI_POLICY_UNKNOWN')),
    CONSTRAINT ck_writing_request_type CHECK (request_type IN ('STANDARD_COVER_LETTER','SHORT_NOTE','CUSTOM_PROMPT','PERSONAL_NARRATIVE','TECHNICAL_RESPONSE','COMPANY_VALUES','OTHER'))
);

CREATE TABLE writing_revisions (
    id BIGSERIAL PRIMARY KEY,
    writing_content_id BIGINT NOT NULL REFERENCES writing_contents(id) ON DELETE CASCADE,
    revision_number INTEGER NOT NULL,
    parent_revision_id BIGINT REFERENCES writing_revisions(id),
    source_sample_id BIGINT,
    content TEXT NOT NULL,
    authorship VARCHAR(30) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    approved_at TIMESTAMPTZ,
    CONSTRAINT uq_writing_revision_number UNIQUE(writing_content_id, revision_number),
    CONSTRAINT ck_writing_revision_authorship CHECK (authorship IN ('USER','AI_ASSISTED','AI_GENERATED')),
    CONSTRAINT ck_writing_revision_status CHECK (status IN ('DRAFT','APPROVED','SUPERSEDED'))
);

CREATE TABLE writing_samples (
    id BIGSERIAL PRIMARY KEY,
    user_key VARCHAR(100) NOT NULL,
    writing_revision_id BIGINT NOT NULL UNIQUE REFERENCES writing_revisions(id),
    artifact_type VARCHAR(50) NOT NULL,
    title VARCHAR(500) NOT NULL,
    archetypes TEXT NOT NULL,
    approved BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

ALTER TABLE writing_revisions
    ADD CONSTRAINT fk_writing_revision_source_sample FOREIGN KEY(source_sample_id) REFERENCES writing_samples(id);

CREATE TABLE writing_artifacts (
    id BIGSERIAL PRIMARY KEY,
    writing_revision_id BIGINT NOT NULL REFERENCES writing_revisions(id),
    career_material_id BIGINT NOT NULL UNIQUE REFERENCES career_materials(id),
    document_format VARCHAR(10) NOT NULL,
    filename VARCHAR(500) NOT NULL,
    mime_type VARCHAR(150) NOT NULL,
    byte_size BIGINT NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    renderer_version VARCHAR(100) NOT NULL,
    selected_for_application BOOLEAN NOT NULL DEFAULT FALSE,
    generated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_writing_revision_format UNIQUE(writing_revision_id, document_format),
    CONSTRAINT ck_writing_artifact_format CHECK (document_format IN ('PDF','DOCX'))
);

CREATE UNIQUE INDEX uq_selected_writing_artifact
    ON writing_artifacts((1)) WHERE selected_for_application;

CREATE TABLE writing_checks (
    id BIGSERIAL PRIMARY KEY,
    writing_revision_id BIGINT NOT NULL REFERENCES writing_revisions(id) ON DELETE CASCADE,
    check_key VARCHAR(100) NOT NULL,
    category VARCHAR(20) NOT NULL,
    message TEXT NOT NULL,
    state VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    resolved_at TIMESTAMPTZ,
    CONSTRAINT ck_writing_check_category CHECK (category IN ('SPELLING','GRAMMAR','STYLE','READINESS')),
    CONSTRAINT ck_writing_check_state CHECK (state IN ('OPEN','USER_CHANGED','RECHECKED','RESOLVED'))
);

DROP INDEX uq_selected_writing_artifact;
CREATE UNIQUE INDEX uq_selected_writing_artifact_per_content
    ON writing_artifacts(writing_revision_id) WHERE selected_for_application;

ALTER TABLE career_materials DROP CONSTRAINT ck_user_application_material_lineage;
ALTER TABLE career_materials ADD CONSTRAINT ck_user_application_material_lineage
    CHECK (artifact_scope <> 'APPLICATION_USER' OR
        (material_type = 'COVER_LETTER'
         AND mime_type IN ('application/pdf','application/vnd.openxmlformats-officedocument.wordprocessingml.document')
         AND content_sha256 IS NOT NULL
         AND generation_lineage_json IS NOT NULL));
