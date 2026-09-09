ALTER TABLE preparation_approval_items
    ADD COLUMN material_sha256 VARCHAR(64),
    ADD COLUMN material_original_filename VARCHAR(255),
    ADD COLUMN material_artifact_scope VARCHAR(30),
    ADD COLUMN material_generation_version INTEGER;

UPDATE preparation_approval_items i SET material_sha256=m.content_sha256,
    material_original_filename=m.original_filename, material_artifact_scope='PROFILE'
FROM career_materials m WHERE i.material_id=m.id;

ALTER TABLE preparation_approval_items ADD CONSTRAINT ck_frozen_material_digest
    CHECK (material_id IS NULL OR (material_sha256 IS NOT NULL AND material_original_filename IS NOT NULL));

CREATE TABLE preparation_review_materials (
    id BIGSERIAL PRIMARY KEY,
    review_id BIGINT NOT NULL REFERENCES preparation_reviews(id) ON DELETE CASCADE,
    preparation_approval_id BIGINT NOT NULL REFERENCES preparation_approvals(id),
    preparation_approval_item_id BIGINT NOT NULL REFERENCES preparation_approval_items(id),
    material_id BIGINT NOT NULL REFERENCES career_materials(id),
    material_type VARCHAR(30) NOT NULL,
    filename VARCHAR(255) NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    generation_version INTEGER,
    upload_result_id BIGINT REFERENCES material_upload_results(id),
    upload_status VARCHAR(70) NOT NULL,
    display_order INTEGER NOT NULL,
    CONSTRAINT uq_preparation_review_material_item UNIQUE (review_id, preparation_approval_item_id),
    CONSTRAINT ck_preparation_review_material_sha CHECK (sha256 ~ '^[0-9a-f]{64}$')
);
