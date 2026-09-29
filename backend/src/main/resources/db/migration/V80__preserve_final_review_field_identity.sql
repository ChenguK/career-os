ALTER TABLE preparation_review_fields
    ALTER COLUMN canonical_key TYPE VARCHAR(200),
    ADD COLUMN identity_kind VARCHAR(30) NOT NULL DEFAULT 'CANONICAL_KEY',
    ADD COLUMN provider_field_id VARCHAR(200);

ALTER TABLE preparation_review_fields
    ADD CONSTRAINT ck_preparation_review_field_identity_kind
    CHECK (identity_kind IN ('CANONICAL_KEY', 'PROVIDER_EXTERNAL_ID'));

UPDATE preparation_review_fields
SET provider_field_id = canonical_key
WHERE provider_field_id IS NULL;
