ALTER TABLE approved_answers
    ADD COLUMN first_found_on VARCHAR(200);

COMMENT ON COLUMN approved_answers.first_found_on IS
    'Immutable display provenance for where the reusable question was first encountered; NULL means historical origin is unknown.';

-- These profile-backed questions were created by CareerOS itself before origin
-- provenance was persisted. This bounded backfill is supported by the existing
-- source/field contract and the user's explicit confirmation; no employer origin
-- is inferred.
UPDATE approved_answers
SET first_found_on = 'CareerOS'
WHERE answer_source = 'APPLICANT_PROFILE'
  AND profile_field IN ('WILLING_TO_RELOCATE', 'WILLING_TO_TRAVEL', 'MINIMUM_SALARY')
  AND first_found_on IS NULL;
