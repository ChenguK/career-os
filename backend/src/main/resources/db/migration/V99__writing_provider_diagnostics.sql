-- New attempts preserve safe transport evidence separately from prose and historical normalized outcomes.
ALTER TABLE writing_intelligence_steps ADD COLUMN failure_diagnostics_json TEXT;
ALTER TABLE writing_intelligence_steps ADD COLUMN provider_request_metadata_json TEXT;
-- An explicit retry is a new attempt, not an overwrite of the failed request's identity/history.
ALTER TABLE writing_semantic_requests DROP CONSTRAINT writing_semantic_requests_writing_revision_id_fingerprint_key;
CREATE INDEX ix_writing_semantic_fingerprint ON writing_semantic_requests(writing_revision_id,fingerprint,id DESC);
