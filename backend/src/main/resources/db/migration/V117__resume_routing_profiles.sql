CREATE TABLE resume_routing_profiles (
    material_id bigint PRIMARY KEY REFERENCES career_materials(id) ON DELETE CASCADE,
    profile_json text NOT NULL,
    material_digest varchar(64)
);
ALTER TABLE application_resume_selection_events
    ADD COLUMN selection_reason text;
