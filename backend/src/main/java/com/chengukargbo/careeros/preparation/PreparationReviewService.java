package com.chengukargbo.careeros.preparation;

import static com.chengukargbo.careeros.preparation.PreparationReviewDtos.*;

import com.chengukargbo.careeros.automation.ApplicationAutomationService;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;
import com.chengukargbo.careeros.preparation.PreparationEnums.*;
import com.chengukargbo.careeros.questions.QuestionEnums.Status;
import com.chengukargbo.careeros.questions.QuestionReviewSnapshotService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
@Transactional
public class PreparationReviewService {
    private final ApplicationPreparationSessionRepository sessions;
    private final ApprovedFieldPlanRepository plans;
    private final ApprovedFieldPlanItemRepository items;
    private final FieldPreparationResultRepository results;
    private final PreparationReviewRepository reviews;
    private final PreparationSessionEventRepository events;
    private final QuestionReviewSnapshotService questions;
    private final ApplicationAutomationService automation;
    private final PreparationApprovalRepository approvals;
    private final MaterialUploadResultRepository uploads;
    private MaterialUploadProviderVerificationRepository uploadVerifications;
    private FinalReviewCompletenessService completeness;
    private FormObservationSnapshotRepository snapshots;
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Autowired
    public PreparationReviewService(
            ApplicationPreparationSessionRepository s,
            ApprovedFieldPlanRepository p,
            ApprovedFieldPlanItemRepository i,
            FieldPreparationResultRepository r,
            PreparationReviewRepository reviews,
            PreparationSessionEventRepository e,
            QuestionReviewSnapshotService q,
            ApplicationAutomationService a,
            PreparationApprovalRepository approvals,
            MaterialUploadResultRepository uploads) {
        sessions = s;
        plans = p;
        items = i;
        results = r;
        this.reviews = reviews;
        events = e;
        questions = q;
        automation = a;
        this.approvals = approvals;
        this.uploads = uploads;
    }

    PreparationReviewService(
            ApplicationPreparationSessionRepository s,
            ApprovedFieldPlanRepository p,
            ApprovedFieldPlanItemRepository i,
            FieldPreparationResultRepository r,
            PreparationReviewRepository reviews,
            PreparationSessionEventRepository e,
            QuestionReviewSnapshotService q,
            ApplicationAutomationService a) {
        this(s, p, i, r, reviews, e, q, a, null, null);
    }

    @Autowired(required = false)
    void setUploadVerifications(MaterialUploadProviderVerificationRepository value) {
        uploadVerifications = value;
    }

    @Autowired(required = false)
    void setCompleteness(FinalReviewCompletenessService value) {
        completeness = value;
    }

    @Autowired(required = false)
    void setSnapshots(FormObservationSnapshotRepository value) {
        snapshots = value;
    }

    @Autowired(required = false)
    void setJdbc(org.springframework.jdbc.core.JdbcTemplate value) {
        jdbc = value;
    }

    public Response create(Long applicationId, Long sessionId, CreateRequest request) {
        ApplicationPreparationSession session = session(applicationId, sessionId);
        if (session.getState() != SessionState.PREPARING_FIELDS) {
            throw new BusinessValidationException(
                    "Field preparation must complete before review generation");
        }
        if (reviews.findBySessionId(sessionId).isPresent()) {
            throw new BusinessValidationException("A review already exists for this session");
        }
        ApprovedFieldPlan plan =
                plans.findBySessionId(sessionId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Approved field plan not found"));
        List<ApprovedFieldPlanItem> planItems =
                items.findByPlanIdOrderByDisplayOrderAscIdAsc(plan.getId());
        List<FieldPreparationResult> fieldResults =
                results.findByPlanItemPlanIdOrderByPlanItemDisplayOrderAscIdAsc(plan.getId());
        if (fieldResults.size() != planItems.size()) {
            throw new BusinessValidationException("Field preparation results are incomplete");
        }
        if (fieldResults.stream()
                .anyMatch(r -> r.getOutcome() == FieldPreparationResult.Outcome.FAILED)) {
            throw new BusinessValidationException(
                    "Failed fields must be resolved before review generation");
        }
        List<QuestionReviewSnapshotService.Item> unresolved = questions.unresolved(applicationId);
        validateScreenshots(request.screenshots());
        PreparationApproval approval =
                approvals == null
                        ? null
                        : approvals
                                .findFirstByApplicationIdOrderByVersionNumberDescIdDesc(
                                        applicationId)
                                .filter(a -> a.getSession().getId().equals(sessionId))
                                .orElse(null);
        List<MaterialEvidence> materials =
                approval == null ? List.of() : materialEvidence(applicationId, approval);
        String hash = hash(planItems, fieldResults, unresolved, request.screenshots(), materials);
        PreparationReview review = new PreparationReview(session, hash);
        Map<Long, FieldPreparationResult> byItem = new HashMap<>();
        for (var r : fieldResults) {
            byItem.put(r.getPlanItem().getId(), r);
        }
        for (var item : planItems) {
            review.addField(item, byItem.get(item.getId()));
        }
        for (var q : unresolved) {
            review.addQuestion(
                    q.id(),
                    q.canonicalKey(),
                    q.questionText(),
                    q.answerType(),
                    q.required(),
                    q.status(),
                    q.status() == Status.BLOCKED
                            ? PreparationReviewQuestion.Category.BLOCKED
                            : PreparationReviewQuestion.Category.UNANSWERED);
        }
        for (var screenshot : request.screenshots()) {
            review.addScreenshot(
                    screenshot.reference().trim(),
                    trim(screenshot.pageKey()),
                    screenshot.capturedAt());
        }
        PreparationApproval frozenApproval = approval;
        materials.forEach(
                m -> review.addMaterial(frozenApproval, m.item(), m.result(), m.status()));
        PreparationReview saved = reviews.saveAndFlush(review);
        session.readyForReview();
        sessions.saveAndFlush(session);
        automation.reviewPackageReady(applicationId);
        events.save(
                new PreparationSessionEvent(
                        session,
                        EventType.REVIEW_GENERATED,
                        false,
                        "Preparation review package generated for manual review",
                        session.getCurrentPage(),
                        session.getCurrentQuestion()));
        return response(saved);
    }

    @Transactional(readOnly = true)
    public Response get(Long applicationId, Long sessionId) {
        session(applicationId, sessionId);
        return response(
                reviews.findBySessionId(sessionId)
                        .orElseThrow(
                                () ->
                                        new BusinessValidationException(
                                                "Preparation review not found")));
    }

    private void validateScreenshots(List<ScreenshotInput> values) {
        Set<String> refs = new HashSet<>();
        for (var value : values) {
            String ref = value.reference().trim();
            if (!refs.add(ref)) {
                throw new BusinessValidationException("Duplicate screenshot reference");
            }
            String lower = ref.toLowerCase(Locale.ROOT);
            if (lower.startsWith("file:") || ref.startsWith("/") || ref.contains("..")) {
                throw new BusinessValidationException(
                        "Screenshot reference must be an application-safe reference");
            }
        }
    }

    private String hash(
            List<ApprovedFieldPlanItem> fields,
            List<FieldPreparationResult> results,
            List<QuestionReviewSnapshotService.Item> questions,
            List<ScreenshotInput> shots,
            List<MaterialEvidence> materials) {
        StringBuilder b = new StringBuilder();
        fields.forEach(
                f ->
                        b.append("F|")
                                .append(f.getId())
                                .append('|')
                                .append(f.getCanonicalKey())
                                .append('|')
                                .append(f.getAnswerType())
                                .append('|')
                                .append(f.getTextValue())
                                .append('|')
                                .append(f.getBooleanValue())
                                .append('|')
                                .append(f.getNumberValue())
                                .append('|')
                                .append(f.getValueSource())
                                .append('|'));
        results.forEach(
                r ->
                        b.append("R|")
                                .append(r.getPlanItem().getId())
                                .append('|')
                                .append(r.getOutcome())
                                .append('|')
                                .append(r.getSafeMessage())
                                .append('|')
                                .append(r.getPreparedAt())
                                .append('|'));
        questions.forEach(
                q ->
                        b.append("Q|")
                                .append(q.id())
                                .append('|')
                                .append(q.canonicalKey())
                                .append('|')
                                .append(q.questionText())
                                .append('|')
                                .append(q.answerType())
                                .append('|')
                                .append(q.required())
                                .append('|')
                                .append(q.status())
                                .append('|'));
        shots.forEach(
                s ->
                        b.append("S|")
                                .append(s.reference().trim())
                                .append('|')
                                .append(trim(s.pageKey()))
                                .append('|')
                                .append(s.capturedAt())
                                .append('|'));
        materials.forEach(
                m ->
                        b.append("M|")
                                .append(m.item().getId())
                                .append('|')
                                .append(m.item().getMaterialId())
                                .append('|')
                                .append(m.item().getMaterialType())
                                .append('|')
                                .append(m.item().getMaterialOriginalFilename())
                                .append('|')
                                .append(m.item().getMaterialSha256())
                                .append('|')
                                .append(m.item().getMaterialGenerationVersion())
                                .append('|')
                                .append(m.result() == null ? null : m.result().getId())
                                .append('|')
                                .append(m.status())
                                .append('|'));
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(b.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private ApplicationPreparationSession session(Long app, Long id) {
        return sessions.findByIdAndApplicationId(id, app)
                .orElseThrow(
                        () ->
                                new BusinessValidationException(
                                        "Preparation session not found for application"));
    }

    Response response(PreparationReview r) {
        List<Question> unanswered =
                r.getQuestions().stream()
                        .filter(
                                q ->
                                        q.getCategory()
                                                == PreparationReviewQuestion.Category.UNANSWERED)
                        .map(this::question)
                        .toList();
        List<Question> blocked =
                r.getQuestions().stream()
                        .filter(q -> q.getCategory() == PreparationReviewQuestion.Category.BLOCKED)
                        .map(this::question)
                        .toList();
        List<String> completenessBlockers =
                completeness == null || snapshots == null
                        ? List.of()
                        : snapshots
                                .findFirstByFormTargetApplicationIdOrderBySequenceNumberDesc(
                                        r.getSession().getApplication().getId())
                                .filter(
                                        s ->
                                                s.getPreparationSession() != null
                                                        && s.getPreparationSession()
                                                                .getId()
                                                                .equals(r.getSession().getId()))
                                .map(completeness::blockers)
                                .orElse(List.of());
        boolean eligible =
                completenessBlockers.isEmpty()
                        && unanswered.stream().noneMatch(Question::required)
                        && blocked.stream().noneMatch(Question::required);
        return new Response(
                r.getId(),
                r.getSession().getId(),
                r.getSnapshotHash(),
                r.getGeneratedAt(),
                eligible,
                completenessBlockers,
                r.getFields().stream()
                        .map(
                                f ->
                                        new Field(
                                                f.getReviewIdentity(),
                                                f.getIdentityKind().name(),
                                                f.getProviderFieldId(),
                                                f.getCanonicalKey(),
                                                f.getAnswerType(),
                                                f.getTextValue(),
                                                f.getBooleanValue(),
                                                f.getNumberValue(),
                                                f.getValueSource(),
                                                f.getOutcome(),
                                                f.getSafeMessage(),
                                                f.getPreparedAt()))
                        .toList(),
                unanswered,
                blocked,
                r.getScreenshots().stream()
                        .map(
                                s ->
                                        new Screenshot(
                                                s.getReference(),
                                                s.getPageKey(),
                                                s.getCapturedAt()))
                        .toList(),
                r.getMaterials().stream()
                        .map(
                                m ->
                                        new Material(
                                                m.getApprovalId(),
                                                m.getApprovalItemId(),
                                                m.getMaterialId(),
                                                m.getMaterialType(),
                                                m.getFilename(),
                                                m.getSha256(),
                                                m.getGenerationVersion(),
                                                m.getUploadResultId(),
                                                currentMaterialStatus(m)))
                        .toList(),
                humanProviderSections(
                        r.getSession().getApplication().getId(), r.getSession().getId()));
    }

    private List<HumanProviderSection> humanProviderSections(Long applicationId, Long sessionId) {
        if (jdbc == null) {
            return List.of();
        }
        return jdbc.query(
                "select b.id,b.section_label,b.completion_disposition,b.semantic_content_validated,exists(select 1 from user_owned_projects p where p.source_human_provider_boundary_id=b.id) from human_provider_input_boundaries b where b.application_id=? and b.preparation_session_id=? and b.state='COMPLETED' order by b.id",
                (rs, row) ->
                        new HumanProviderSection(
                                rs.getLong(1),
                                rs.getString(2),
                                rs.getString(3),
                                rs.getBoolean(4),
                                rs.getBoolean(5)),
                applicationId,
                sessionId);
    }

    private String currentMaterialStatus(PreparationReviewMaterial material) {
        if (uploadVerifications == null || material.getUploadResultId() == null) {
            return material.getUploadStatus();
        }
        return uploadVerifications
                .findByUploadResultId(material.getUploadResultId())
                .map(v -> v.getOutcome().name())
                .orElse(material.getUploadStatus());
    }

    private List<MaterialEvidence> materialEvidence(
            Long applicationId, PreparationApproval approval) {
        List<MaterialEvidence> out = new ArrayList<>();
        for (var item : approval.getItems()) {
            if (!"UPLOAD".equals(item.getItemKind())) {
                continue;
            }
            if (item.getMaterialId() == null
                    || item.getMaterialSha256() == null
                    || item.getMaterialOriginalFilename() == null) {
                throw new BusinessValidationException("Preparation material lineage is incomplete");
            }
            MaterialUploadResult result =
                    uploads.findByApplicationIdOrderByOccurredAtDescIdDesc(applicationId).stream()
                            .filter(
                                    r ->
                                            Objects.equals(
                                                            r.getSessionId(),
                                                            approval.getSession().getId())
                                                    && Objects.equals(
                                                            r.getSnapshotId(),
                                                            approval.getSnapshot().getId())
                                                    && Objects.equals(
                                                            r.getMaterialId(), item.getMaterialId())
                                                    && Objects.equals(
                                                            r.getExternalId(),
                                                            item.getExternalId()))
                            .findFirst()
                            .orElse(null);
            String status =
                    result == null
                            ? "APPROVED_NOT_UPLOADED"
                            : uploadVerifications == null
                                    ? result.getStatus().name()
                                    : uploadVerifications
                                            .findByUploadResultId(result.getId())
                                            .map(v -> v.getOutcome().name())
                                            .orElseGet(() -> result.getStatus().name());
            out.add(new MaterialEvidence(item, result, status));
        }
        return List.copyOf(out);
    }

    private record MaterialEvidence(
            PreparationApprovalItem item, MaterialUploadResult result, String status) {}

    private Question question(PreparationReviewQuestion q) {
        return new Question(
                q.getApplicationQuestionId(),
                q.getCanonicalKey(),
                q.getQuestionText(),
                q.getAnswerType(),
                q.isRequired(),
                q.getQuestionStatus(),
                q.getCategory());
    }

    private String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
