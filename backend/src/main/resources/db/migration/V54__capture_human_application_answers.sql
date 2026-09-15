CREATE TABLE human_application_answer_captures (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id),
    snapshot_id BIGINT NOT NULL REFERENCES form_observation_snapshots(id),
    preparation_approval_id BIGINT NOT NULL REFERENCES preparation_approvals(id),
    human_review_task_id BIGINT NOT NULL REFERENCES application_human_review_tasks(id),
    supervised_browser_session_id BIGINT NOT NULL REFERENCES supervised_browser_sessions(id),
    provider VARCHAR(40) NOT NULL,
    form_external_key VARCHAR(200) NOT NULL,
    captured_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_human_answer_capture_browser UNIQUE (supervised_browser_session_id),
    CONSTRAINT ck_human_answer_capture_provider CHECK (btrim(provider) <> ''),
    CONSTRAINT ck_human_answer_capture_form CHECK (btrim(form_external_key) <> '')
);

CREATE TABLE human_application_answer_values (
    id BIGSERIAL PRIMARY KEY,
    capture_id BIGINT NOT NULL REFERENCES human_application_answer_captures(id),
    external_field_id VARCHAR(200) NOT NULL,
    question_fingerprint CHAR(64) NOT NULL,
    canonical_key VARCHAR(80),
    control_type VARCHAR(30) NOT NULL,
    value_json TEXT NOT NULL,
    provenance VARCHAR(40) NOT NULL,
    required BOOLEAN NOT NULL,
    application_scoped BOOLEAN NOT NULL,
    CONSTRAINT uq_human_answer_value_field UNIQUE (capture_id, external_field_id),
    CONSTRAINT ck_human_answer_value_field CHECK (btrim(external_field_id) <> ''),
    CONSTRAINT ck_human_answer_value_fingerprint CHECK (question_fingerprint ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_human_answer_value_type CHECK (control_type IN ('TEXT','NUMBER','BOOLEAN','SINGLE_SELECT','MULTI_SELECT')),
    CONSTRAINT ck_human_answer_value_provenance CHECK (provenance IN ('CAREEROS_UNCHANGED','USER_ENTERED','USER_EDITED','USER_SELECTED','EXISTING_PROVIDER_VALUE','UNKNOWN'))
);

CREATE INDEX ix_human_answer_capture_application
    ON human_application_answer_captures(application_id, id DESC);

ALTER TABLE text_restoration_authorizations
    ADD COLUMN captured_answer_set_id BIGINT REFERENCES human_application_answer_captures(id);

ALTER TABLE text_restoration_authorization_items
    ADD COLUMN value_format VARCHAR(20) NOT NULL DEFAULT 'RAW_TEXT',
    ADD CONSTRAINT ck_text_restoration_item_value_format
        CHECK (value_format IN ('RAW_TEXT', 'JSON'));
