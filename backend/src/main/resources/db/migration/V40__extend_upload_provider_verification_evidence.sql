ALTER TABLE material_upload_provider_verifications
    ADD COLUMN upload_target_present BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN direct_transfer_attempted BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN direct_transfer_succeeded BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN direct_transfer_failed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN direct_transfer_duration_ms INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN file_association_recognized BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN target_field_correlated BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN provider_errors_present BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE material_upload_provider_verifications
    ADD CONSTRAINT ck_upload_verification_transfer_duration
    CHECK (direct_transfer_duration_ms BETWEEN 0 AND 60000);
