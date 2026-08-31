ALTER TABLE automation_batches ADD COLUMN owner_key VARCHAR(80) NOT NULL DEFAULT 'PRIMARY';
ALTER TABLE application_human_review_tasks ADD COLUMN owner_key VARCHAR(80) NOT NULL DEFAULT 'PRIMARY';
