-- Retain prior local task references/projection versions without retaining answers or document contents.
ALTER TABLE local_workflow_recovery_attempts
 ADD COLUMN before_local_state text NOT NULL DEFAULT '{}',
 ADD COLUMN after_local_state text;
