-- Reconciliation never rewrites the execution ledger or grants execution permission.
CREATE TABLE historical_reconciliation_events (
 id uuid PRIMARY KEY,
 application_id bigint NOT NULL REFERENCES applications(id),
 operation_id uuid NOT NULL REFERENCES provider_upload_operations(id),
 event_kind varchar(32) NOT NULL CHECK(event_kind IN ('EVIDENCE','NO_EVIDENCE','ASSESSMENT','DECISION')),
 source varchar(40) NOT NULL,
 proposed_outcome varchar(48) NOT NULL CHECK(proposed_outcome IN ('CONFIRMED_SUBMITTED','EXISTING_DRAFT_OR_ATTACHMENTS','VERIFIED_NO_APPLICATION_CHANGING_EFFECT','UNRESOLVED')),
 confirmed_outcome varchar(48) CHECK(confirmed_outcome IN ('CONFIRMED_SUBMITTED','EXISTING_DRAFT_OR_ATTACHMENTS','VERIFIED_NO_APPLICATION_CHANGING_EFFECT','UNRESOLVED')),
 description text NOT NULL,
 source_reference varchar(1000),
 evidence_date timestamptz,
 content_sha256 varchar(64) NOT NULL,
 storage_key varchar(36),
 byte_count bigint NOT NULL DEFAULT 0 CHECK(byte_count BETWEEN 0 AND 5242880),
 mime_type varchar(80),
 actor varchar(120) NOT NULL,
 supersedes_id uuid REFERENCES historical_reconciliation_events(id),
 evidence_ids uuid[] NOT NULL DEFAULT '{}',
 assessment_json text NOT NULL,
 created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(operation_id,event_kind,content_sha256)
);
CREATE INDEX historical_reconciliation_application_idx ON historical_reconciliation_events(application_id,operation_id,created_at);
CREATE FUNCTION protect_historical_reconciliation_events() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN RAISE EXCEPTION 'Historical reconciliation events are append-only'; END $$;
CREATE TRIGGER historical_reconciliation_immutable BEFORE UPDATE OR DELETE ON historical_reconciliation_events
 FOR EACH ROW EXECUTE FUNCTION protect_historical_reconciliation_events();
