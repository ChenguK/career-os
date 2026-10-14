CREATE TABLE application_resume_selection_events (
    id BIGSERIAL PRIMARY KEY,
    application_id BIGINT NOT NULL REFERENCES applications(id),
    previous_material_id BIGINT REFERENCES career_materials(id),
    selected_material_id BIGINT NOT NULL REFERENCES career_materials(id),
    confirmed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ON application_resume_selection_events(application_id, id);
