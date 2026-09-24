ALTER TABLE generated_application_responses
    ADD COLUMN question_intent VARCHAR(50) NOT NULL DEFAULT 'UNKNOWN',
    ADD COLUMN answer_provenance VARCHAR(40) NOT NULL DEFAULT 'UNKNOWN',
    ADD COLUMN employer_writing_policy VARCHAR(40) NOT NULL DEFAULT 'UNKNOWN',
    ADD COLUMN response_readiness VARCHAR(50) NOT NULL DEFAULT 'DRAFT_REQUIRES_USER_WORK',
    ADD COLUMN policy_evidence_hash VARCHAR(64);

ALTER TABLE generated_application_responses
    ADD CONSTRAINT ck_generated_response_question_intent CHECK (question_intent IN
        ('EMPLOYER_INTEREST','ROLE_INTEREST','QUALIFICATION','EXPERIENCE_EXAMPLE','TECHNICAL_EXPLANATION',
         'VALUES_ALIGNMENT','CAREER_MOTIVATION','LOGISTICS','LEGAL_OR_ELIGIBILITY',
         'DEMOGRAPHIC_OR_VOLUNTARY_DISCLOSURE','OTHER_NARRATIVE','UNKNOWN')),
    ADD CONSTRAINT ck_generated_response_provenance CHECK (answer_provenance IN
        ('USER_AUTHORED','AI_ASSISTED','AI_GENERATED','IMPORTED_USER_AUTHORED','UNKNOWN')),
    ADD CONSTRAINT ck_generated_response_writing_policy CHECK (employer_writing_policy IN
        ('AI_ALLOWED','AI_ASSISTANCE_ALLOWED','USER_AUTHORED_REQUIRED','UNKNOWN')),
    ADD CONSTRAINT ck_generated_response_readiness CHECK (response_readiness IN
        ('NO_RESPONSE','DRAFT_REQUIRES_USER_WORK','MISSING_EMPLOYER_CONTEXT','USER_AUTHORED_AWAITING_APPROVAL',
         'AI_RESPONSE_AWAITING_APPROVAL','USER_AUTHORED_REQUIRED','APPROVED','EXPLICITLY_SKIPPED','BLOCKED_BY_POLICY')),
    ADD CONSTRAINT ck_generated_response_policy_evidence_hash CHECK
        (policy_evidence_hash IS NULL OR policy_evidence_hash ~ '^[0-9a-f]{64}$');

COMMENT ON COLUMN generated_application_responses.answer_provenance IS
    'UNKNOWN for historical rows unless an explicit authoritative authorship action established provenance.';
COMMENT ON COLUMN generated_application_responses.policy_evidence_hash IS
    'SHA-256 of bounded employer/application instruction evidence; never stores a full page.';
