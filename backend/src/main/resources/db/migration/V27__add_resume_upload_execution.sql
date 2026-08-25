CREATE TABLE material_upload_byte_capabilities (
    id BIGSERIAL PRIMARY KEY,
    authorization_id BIGINT NOT NULL UNIQUE REFERENCES material_upload_authorizations(id),
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    issued_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    fetched_at TIMESTAMPTZ,
    CONSTRAINT ck_material_byte_token_hash CHECK (token_hash ~ '^[0-9a-f]{64}$')
);

CREATE TABLE material_upload_results (
    id BIGSERIAL PRIMARY KEY,
    authorization_id BIGINT NOT NULL UNIQUE REFERENCES material_upload_authorizations(id),
    application_id BIGINT NOT NULL REFERENCES applications(id),
    session_id BIGINT NOT NULL REFERENCES application_preparation_sessions(id),
    snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
    career_material_id BIGINT NOT NULL REFERENCES career_materials(id),
    provider VARCHAR(30) NOT NULL,
    external_id VARCHAR(200) NOT NULL,
    status VARCHAR(60) NOT NULL,
    interaction_count INTEGER NOT NULL,
    safe_message VARCHAR(500),
    occurred_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_material_upload_result_provider CHECK (provider = 'ASHBY'),
    CONSTRAINT ck_material_upload_interaction_count CHECK (interaction_count BETWEEN 0 AND 1)
);

CREATE INDEX ix_material_upload_results_application
    ON material_upload_results(application_id, occurred_at DESC, id DESC);
