CREATE UNIQUE INDEX uq_guarded_selection_interaction_once ON guarded_field_execution_events(attempt_id,plan_item_id)
 WHERE state='INTERACTION_STARTED';
