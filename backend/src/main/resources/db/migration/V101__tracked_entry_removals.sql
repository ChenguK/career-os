CREATE TABLE tracked_entry_removals (
    job_opportunity_id BIGINT PRIMARY KEY REFERENCES job_opportunities(id),
    removed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
