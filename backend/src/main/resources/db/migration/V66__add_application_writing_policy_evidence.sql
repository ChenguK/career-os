CREATE TABLE application_writing_policy_evidence (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id) ON DELETE CASCADE,
    scope VARCHAR(20) NOT NULL,
    external_control_id VARCHAR(500),
    writing_policy VARCHAR(40) NOT NULL,
    evidence_hash VARCHAR(64) NOT NULL,
    evidence_source VARCHAR(40) NOT NULL,
    observed_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_writing_policy_scope CHECK (scope IN ('APPLICATION','QUESTION')),
    CONSTRAINT ck_writing_policy_value CHECK (writing_policy IN
        ('AI_ALLOWED','AI_ASSISTANCE_ALLOWED','USER_AUTHORED_REQUIRED','UNKNOWN')),
    CONSTRAINT ck_writing_policy_source CHECK (evidence_source IN
        ('APPLICATION_NOTICE','QUESTION_INSTRUCTION','EMPLOYER_TERMS','USER_CONFIRMED')),
    CONSTRAINT ck_writing_policy_evidence_hash CHECK (evidence_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_writing_policy_scope_identity CHECK
        ((scope='APPLICATION' AND external_control_id IS NULL) OR
         (scope='QUESTION' AND external_control_id IS NOT NULL))
);
CREATE INDEX ix_writing_policy_evidence_application
    ON application_writing_policy_evidence(application_id, observed_at DESC);
