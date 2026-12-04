package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@Service
@Transactional
public class GuardedFieldProgressService {
    public record Event(
            Long planItemId,
            String phase,
            String state,
            String failureCategory,
            boolean interactionBegan) {}

    private final JdbcTemplate jdbc;
    private final ApplicationExecutionOperationService executions;

    GuardedFieldProgressService(
            JdbcTemplate jdbc, ApplicationExecutionOperationService executions) {
        this.jdbc = jdbc;
        this.executions = executions;
    }

    public void record(Long app, Long authorization, Long attempt, Event event) {
        if (event == null
                || event.planItemId() == null
                || event.phase() == null
                || event.state() == null
                || !Set.of("LOCATING", "INTERACTING", "READBACK", "COMPLETE")
                        .contains(event.phase())
                || !Set.of("NOT_ATTEMPTED", "INTERACTION_STARTED", "RESTORED", "VERIFIED", "FAILED")
                        .contains(event.state())
                || event.failureCategory() != null
                        && !Set.of("SELECTION_OUTCOME_UNCERTAIN", "SELECTION_PRECONDITION_FAILED")
                                .contains(event.failureCategory())) {
            throw new BusinessValidationException("Invalid bounded field checkpoint");
        }
        if (("FAILED".equals(event.state())) != (event.failureCategory() != null)
                || "INTERACTION_STARTED".equals(event.state())
                        && (!event.interactionBegan() || !"INTERACTING".equals(event.phase()))) {
            throw new BusinessValidationException("Field checkpoint transition is invalid");
        }
        if (jdbc.queryForList(
                                "select id from preparation_execution_attempts where id=? and application_id=? and execution_authorization_id=? for update",
                                attempt,
                                app,
                                authorization)
                        .size()
                != 1) {
            throw new BusinessValidationException("Field checkpoint attempt ownership unavailable");
        }
        var roots =
                jdbc.queryForList(
                        "select o.application_execution_operation_id from provider_upload_operations o join preparation_execution_attempts a on a.execution_authorization_id=o.execution_authorization_id join approved_field_plan_items p on p.plan_id=a.field_plan_id join approved_field_selection_bindings b on b.plan_item_id=p.id where a.id=? and a.application_id=? and a.execution_authorization_id=? and p.id=? and o.application_execution_operation_id is not null",
                        attempt,
                        app,
                        authorization,
                        event.planItemId());
        if (roots.size() != 1) {
            throw new BusinessValidationException(
                    "Field checkpoint lacks full execution ownership");
        }
        // Failed observations remain recordable after permission expires; they never authorize
        // another interaction.
        if (!"FAILED".equals(event.state())) {
            executions.requireCurrent(
                    app, (UUID) roots.getFirst().get("application_execution_operation_id"));
        }
        if ("INTERACTION_STARTED".equals(event.state())
                && Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from guarded_field_execution_events where attempt_id=? and plan_item_id=? and state in ('INTERACTION_STARTED','VERIFIED','FAILED'))",
                                Boolean.class,
                                attempt,
                                event.planItemId()))) {
            throw new BusinessValidationException("A begun selection cannot be replayed");
        }
        jdbc.update(
                "insert into guarded_field_execution_events(attempt_id,plan_item_id,phase,state,failure_category,interaction_began) values(?,?,?,?,?,?)",
                attempt,
                event.planItemId(),
                event.phase(),
                event.state(),
                event.failureCategory(),
                event.interactionBegan());
    }
}

@RestController
@RequestMapping(
        "/api/applications/{app}/preparation/execution-authorizations/{authorization}/attempts/{attempt}/field-progress")
class GuardedFieldProgressController {
    private final GuardedFieldProgressService service;

    GuardedFieldProgressController(GuardedFieldProgressService service) {
        this.service = service;
    }

    @PostMapping
    void record(
            @PathVariable Long app,
            @PathVariable Long authorization,
            @PathVariable Long attempt,
            @RequestBody GuardedFieldProgressService.Event event) {
        service.record(app, authorization, attempt, event);
    }
}
