alter table human_provider_input_boundaries
    add column post_completion_state varchar(32),
    add column post_completion_failure_classification varchar(100),
    add column next_boundary varchar(100),
    add column post_completion_observed_at timestamptz;

alter table human_provider_input_boundaries add constraint ck_human_provider_post_completion_state
    check (post_completion_state is null or post_completion_state in
        ('PENDING','SUCCEEDED','FAILED_BROWSER_RETAINED','FAILED_BROWSER_LOST'));

comment on column human_provider_input_boundaries.post_completion_state is
    'Provider-neutral outcome after the completed opaque human boundary; it never rewrites the boundary completion itself.';
