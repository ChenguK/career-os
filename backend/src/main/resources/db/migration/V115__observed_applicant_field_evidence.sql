-- Provider-neutral control evidence; no applicant values and no historical row rewrites.
CREATE TABLE observed_question_field_evidence (
    observed_question_id BIGINT PRIMARY KEY REFERENCES observed_questions(id) ON DELETE CASCADE,
    evidence_json TEXT NOT NULL
);
