ALTER TABLE preparation_human_responses
    ADD COLUMN preparation_approval_id BIGINT REFERENCES preparation_approvals(id),
    ADD COLUMN requirement_required BOOLEAN;

UPDATE preparation_human_responses response
SET preparation_approval_id = (
        SELECT approval.id
        FROM preparation_approvals approval
        WHERE approval.application_id = response.application_id
          AND approval.session_id = response.session_id
          AND approval.snapshot_id = response.snapshot_id
        ORDER BY approval.version_number DESC, approval.id DESC
        LIMIT 1
    ),
    requirement_required = TRUE;

ALTER TABLE preparation_human_responses
    ALTER COLUMN preparation_approval_id SET NOT NULL,
    ALTER COLUMN requirement_required SET NOT NULL;
