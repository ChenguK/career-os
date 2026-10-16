-- No backfill: historical approvals and plans are unchanged.
CREATE TABLE approved_selection_bindings (
 approval_item_id bigint PRIMARY KEY REFERENCES preparation_approval_items(id),
 binding_json text NOT NULL
);
CREATE TABLE approved_field_selection_bindings (
 plan_item_id bigint PRIMARY KEY REFERENCES approved_field_plan_items(id),
 approval_item_id bigint NOT NULL REFERENCES approved_selection_bindings(approval_item_id)
);
CREATE TRIGGER approved_selection_binding_immutable BEFORE UPDATE OR DELETE ON approved_selection_bindings
 FOR EACH ROW EXECUTE FUNCTION protect_historical_reconciliation_events();
CREATE TRIGGER approved_field_selection_binding_immutable BEFORE UPDATE OR DELETE ON approved_field_selection_bindings
 FOR EACH ROW EXECUTE FUNCTION protect_historical_reconciliation_events();
CREATE TABLE guarded_field_execution_events (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 attempt_id bigint NOT NULL REFERENCES preparation_execution_attempts(id),
 plan_item_id bigint NOT NULL REFERENCES approved_field_plan_items(id),
 phase varchar(24) NOT NULL CHECK(phase IN ('LOCATING','INTERACTING','READBACK','COMPLETE')),
 state varchar(24) NOT NULL CHECK(state IN ('NOT_ATTEMPTED','INTERACTION_STARTED','RESTORED','VERIFIED','FAILED')),
 failure_category varchar(48) CHECK(failure_category IN ('SELECTION_OUTCOME_UNCERTAIN','SELECTION_PRECONDITION_FAILED')),
 interaction_began boolean NOT NULL,
 occurred_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE TRIGGER guarded_field_execution_event_immutable BEFORE UPDATE OR DELETE ON guarded_field_execution_events
 FOR EACH ROW EXECUTE FUNCTION protect_historical_reconciliation_events();
