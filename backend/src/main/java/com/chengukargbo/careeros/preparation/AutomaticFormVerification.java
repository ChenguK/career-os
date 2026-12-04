package com.chengukargbo.careeros.preparation;

import com.chengukargbo.careeros.applications.ApplicationRepository;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.handoff.HumanActionRequest.Category;
import com.chengukargbo.careeros.humanreview.HumanReviewService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AutomaticFormVerification {
    private static final String PREFIX = HumanReviewService.FORM_VERIFICATION_PREFIX;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final ApplicationRepository applications;
    private final FormObservationService forms;
    private final ObservationWorkerLaunchService worker;
    private final HumanReviewService tasks;
    private final QuestionReviewService questions;
    private final AtsPreparationPlanService plans;
    private final PreparationAuthorityService authority;
    private final boolean enabled;
    private final long activationApplication;

    AutomaticFormVerification(
            JdbcTemplate jdbc,
            org.springframework.transaction.PlatformTransactionManager transactionManager,
            ApplicationRepository applications,
            FormObservationService forms,
            ObservationWorkerLaunchService worker,
            HumanReviewService tasks,
            QuestionReviewService questions,
            AtsPreparationPlanService plans,
            PreparationAuthorityService authority,
            @Value("${careeros.form-verification.enabled:false}") boolean enabled,
            @Value("${careeros.form-verification.application-id:0}") long activationApplication) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.applications = applications;
        this.forms = forms;
        this.worker = worker;
        this.tasks = tasks;
        this.questions = questions;
        this.plans = plans;
        this.authority = authority;
        this.enabled = enabled;
        this.activationApplication = activationApplication;
    }

    private record Work(
            long task, long attempt, FormObservationService.ReinspectionContext scope) {}

    @Scheduled(fixedDelayString = "${careeros.form-verification.scan-ms:5000}")
    public void dispatch() {
        if (enabled && activationApplication > 0) {
            verify(activationApplication);
        }
    }

    boolean verify(Long app) {
        if (!enabled
                || activationApplication <= 0
                || !Long.valueOf(activationApplication).equals(app)) {
            return false;
        }
        Work work = transaction.execute(tx -> claim(app));
        return perform(app, work);
    }

    /** One read-only option discovery under an existing batch scope, not renewed consent. */
    public boolean discoverAuthorizedOptions(Long app) {
        Work work =
                transaction.execute(
                        tx -> {
                            var scope = eligibleScope(app);
                            if (scope == null) {
                                return null;
                            }
                            var owners =
                                    jdbc.queryForList(
                                            """
                select distinct b.id from automation_batches b join application_batch_items i on i.batch_id=b.id
                where i.application_id=? and i.state='WAITING_FOR_HUMAN' and b.status='PAUSED' and not b.pause_requested
                  and exists(select 1 from application_batch_events e where e.batch_id=b.id
                    and e.event_type in ('BATCH_PREPARATION_AUTHORIZED','BATCH_SUBMISSION_AUTHORIZED') and e.occurred_at>now()-interval '24 hours')
                  and not exists(select 1 from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id
                    where t.application_id=i.application_id and e.event_type='FORM_OPTIONS_DISCOVERY_REQUESTED'
                      and e.safe_metadata_json->>'batchId'=cast(b.id as text))
                """,
                                            Long.class,
                                            app);
                            if (owners.size() != 1
                                    || !Boolean.TRUE.equals(
                                            jdbc.queryForObject(
                                                    """
                select exists(select 1 from observed_questions q join observed_question_field_evidence f on f.observed_question_id=q.id
                  where q.snapshot_id=? and q.required and f.evidence_json::jsonb->>'interactionKind'='AUTOCOMPLETE'
                    and not exists(select 1 from observed_options o where o.observed_question_id=q.id))
                and not exists(select 1 from application_execution_operations where application_id=?)
                and not exists(select 1 from provider_upload_operations where application_id=?)
                and not exists(select 1 from supervised_browser_sessions where application_id=? and ended_at is null)
                """,
                                                    Boolean.class,
                                                    scope.snapshotId(),
                                                    app,
                                                    app,
                                                    app))) {
                                return null;
                            }
                            var task =
                                    tasks.queue(
                                            app,
                                            owners.getFirst(),
                                            Category.REVIEW_REQUIRED_FIELDS,
                                            "Read-only employer option discovery",
                                            PREFIX + scope.sessionId() + ":" + scope.snapshotId(),
                                            scope.sessionId());
                            jdbc.update(
                                    """
                insert into human_intervention_events(human_review_task_id,event_type,resulting_intervention_state,reason_code,safe_metadata_json,created_at)
                values(?,'FORM_OPTIONS_DISCOVERY_REQUESTED','COMPLETED','AUTHORIZED_OPTION_DISCOVERY',jsonb_build_object('batchId',cast(? as bigint),'snapshotId',cast(? as bigint),'capability','ACCESSIBLE_OPTIONS_V1'),now())
                """,
                                    task.id(),
                                    owners.getFirst(),
                                    scope.snapshotId());
                            return new Work(
                                    task.id(),
                                    record(task.id(), "FORM_VERIFICATION_STARTED", null),
                                    scope);
                        });
        return perform(app, work);
    }

    private boolean perform(Long app, Work work) {
        if (work == null) {
            return false;
        }
        try {
            var result = worker.reinspect(app, work.scope().url(), true);
            transaction.executeWithoutResult(
                    tx -> {
                        if (!ownsAttempt(app, work)) {
                            return;
                        }
                        var saved = forms.saveReinspection(app, work.scope(), result, true);
                        tasks.reconcileQueue(app);
                        record(work.task(), "FORM_VERIFICATION_SUCCEEDED", saved.id());
                    });
        } catch (RuntimeException failure) {
            transaction.executeWithoutResult(
                    tx -> {
                        if (ownsAttempt(app, work)) {
                            record(work.task(), "FORM_VERIFICATION_FAILED", null);
                        }
                    });
        }
        return true;
    }

    @Value("${careeros.form-verification.needs-you-max-age:PT0S}")
    private java.time.Duration needsYouMaxAge = java.time.Duration.ZERO;

    public void requestOnOpen(Long app) {
        if (!enabled
                || activationApplication <= 0
                || !Long.valueOf(activationApplication).equals(app)
                || needsYouMaxAge.isZero()
                || needsYouMaxAge.isNegative()) {
            return;
        }
        transaction.executeWithoutResult(
                tx -> {
                    var scope = eligibleScope(app);
                    if (scope == null) {
                        return;
                    }
                    if (tasks.details(app).isEmpty() && questions.get(app).unresolved() == 0) {
                        return;
                    }
                    String state = status(app, scope.snapshotId());
                    if (state != null && !"VERIFIED".equals(state)) {
                        return;
                    }
                    boolean stale =
                            Boolean.TRUE.equals(
                                    jdbc.queryForObject(
                                            """
                select coalesce((select max(e.created_at) from human_intervention_events e
                    join application_human_review_tasks t on t.id=e.human_review_task_id
                    where t.application_id=? and t.external_control_id like 'CAREEROS_FORM_VERIFICATION:%'
                      and e.event_type='FORM_VERIFICATION_SUCCEEDED'
                      and e.safe_metadata_json->>'snapshotId'=cast(s.id as text)),s.observed_at)
                    < now() - cast(? as bigint) * interval '1 second'
                from form_observation_snapshots s where s.id=?
                """,
                                            Boolean.class,
                                            app,
                                            needsYouMaxAge.toSeconds(),
                                            scope.snapshotId()));
                    if (!stale) {
                        return;
                    }
                    var task =
                            tasks.queue(
                                    app,
                                    null,
                                    Category.REVIEW_REQUIRED_FIELDS,
                                    "Read-only employer form verification",
                                    PREFIX + scope.sessionId() + ":" + scope.snapshotId(),
                                    scope.sessionId());
                    record(task.id(), "FORM_VERIFICATION_QUEUED", null);
                });
    }

    private FormObservationService.ReinspectionContext eligibleScope(Long app) {
        if (applications.lockForMaterialSelectionById(app).isEmpty()) {
            return null;
        }
        FormObservationService.ReinspectionContext scope;
        try {
            scope = forms.reinspectionContext(app);
            authority.requireEligible(app);
        } catch (BusinessValidationException unavailable) {
            return null;
        }
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
            select exists(select 1 from application_execution_operations where application_id=?
                and state not in ('FAILED','REVOKED','CHANGES_REQUIRED','RECONCILED_NO_APPLICATION_CHANGE'))
            or exists(select 1 from provider_upload_operations where application_id=?
                and state in ('AUTHORIZED','DISPATCHED','RUNNING','UPLOAD_ATTEMPTED','INDETERMINATE'))
            """,
                        Boolean.class,
                        app,
                        app))) {
            return null;
        }
        return scope;
    }

    private Work claim(Long app) {
        var scope = eligibleScope(app);
        if (scope == null) {
            return null;
        }
        String key = PREFIX + scope.sessionId() + ":" + scope.snapshotId();
        var existing =
                jdbc.queryForList(
                        """
            select t.id from application_human_review_tasks t where t.application_id=?
                and t.external_control_id=? order by t.id desc limit 1
            """,
                        Long.class,
                        app,
                        key);
        String state = status(app, scope.snapshotId());
        if (state != null && !java.util.Set.of("RETRY", "QUEUED").contains(state)) {
            return null;
        }
        boolean opened =
                !existing.isEmpty()
                        && Boolean.TRUE.equals(
                                jdbc.queryForObject(
                                        """
            select exists(select 1 from human_intervention_events
              where human_review_task_id=? and event_type='FORM_VERIFICATION_QUEUED')
            """,
                                        Boolean.class,
                                        existing.getFirst()));
        if (!opened && !preparationReady(app)) {
            return null;
        }
        long task =
                existing.isEmpty()
                        ? tasks.queue(
                                        app,
                                        null,
                                        Category.REVIEW_REQUIRED_FIELDS,
                                        "Read-only employer form verification",
                                        key,
                                        scope.sessionId())
                                .id()
                        : existing.getFirst();
        long attempt = record(task, "FORM_VERIFICATION_STARTED", null);
        return new Work(task, attempt, scope);
    }

    private boolean preparationReady(Long app) {
        var review = questions.get(app);
        if (review.items().stream().anyMatch(q -> q.required() && !"APPROVED".equals(q.state()))) {
            return false;
        }
        var plan = plans.get(app);
        if (plan.items().stream()
                .anyMatch(
                        item ->
                                item.required()
                                        && item.status() != AtsPreparationPlanDtos.ItemStatus.READY
                                        && (item.kind() == AtsPreparationPlanDtos.ItemKind.UPLOAD
                                                || review.items().stream()
                                                        .noneMatch(
                                                                question ->
                                                                        question.externalId()
                                                                                        .equals(
                                                                                                item
                                                                                                        .externalId())
                                                                                && "APPROVED"
                                                                                        .equals(
                                                                                                question
                                                                                                        .state()))))) {
            return false;
        }
        var cover = tasks.coverLetterStep(app, plan);
        if (cover.recommended()
                && !cover.skipped()
                && plan.items().stream()
                        .noneMatch(
                                i ->
                                        "UPLOAD_COVER_LETTER".equals(i.inputType())
                                                && i.status()
                                                        == AtsPreparationPlanDtos.ItemStatus
                                                                .READY)) {
            return false;
        }
        return true;
    }

    private boolean ownsAttempt(Long app, Work work) {
        applications.lockForMaterialSelectionById(app).orElseThrow();
        Long latest =
                jdbc.queryForObject(
                        "select max(id) from human_intervention_events where human_review_task_id=?",
                        Long.class,
                        work.task());
        return Long.valueOf(work.attempt()).equals(latest);
    }

    private long record(long task, String event, Long snapshot) {
        return jdbc.queryForObject(
                """
            insert into human_intervention_events(human_review_task_id,event_type,resulting_intervention_state,
                reason_code,safe_metadata_json,created_at)
            values (?,?,'COMPLETED',?,jsonb_build_object('snapshotId',cast(? as bigint)),now()) returning id
            """,
                Long.class,
                task,
                event,
                event,
                snapshot);
    }

    public String status(Long app, Long snapshot) {
        if (!enabled || activationApplication != app) {
            return null;
        }
        return jdbc.query(
                """
            select case
                when e.event_type='FORM_VERIFICATION_QUEUED' then 'QUEUED'
                when e.event_type='FORM_VERIFICATION_SUCCEEDED' then 'VERIFIED'
                when e.event_type='FORM_VERIFICATION_STARTED' and e.created_at>now()-interval '2 minutes' then 'CHECKING'
                when e.event_type in ('FORM_VERIFICATION_FAILED','FORM_VERIFICATION_STARTED')
                    and (select count(*) from human_intervention_events attempts
                        where attempts.human_review_task_id=t.id and attempts.event_type='FORM_VERIFICATION_STARTED')<2
                    then case when e.created_at>now()-interval '2 minutes' then 'COOLDOWN' else 'RETRY' end
                else 'FAILED' end
            from human_intervention_events e join application_human_review_tasks t on t.id=e.human_review_task_id
            where t.application_id=? and t.external_control_id like 'CAREEROS_FORM_VERIFICATION:%'
              and (t.external_control_id like '%:'||cast(? as bigint) or e.safe_metadata_json->>'snapshotId'=cast(? as text))
            order by e.id desc limit 1
            """,
                rs -> rs.next() ? rs.getString(1) : null, app, snapshot, snapshot);
    }
}
