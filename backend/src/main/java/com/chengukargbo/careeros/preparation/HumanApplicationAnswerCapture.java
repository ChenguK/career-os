package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.*;

@Entity
@Immutable
@Table(name = "human_application_answer_captures")
public class HumanApplicationAnswerCapture {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "snapshot_id")
    private FormObservationSnapshot snapshot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "preparation_approval_id")
    private PreparationApproval approval;

    @Column(name = "human_review_task_id", nullable = false)
    private Long humanReviewTaskId;

    @Column(name = "supervised_browser_session_id", nullable = false)
    private Long supervisedBrowserSessionId;

    @Column(nullable = false, length = 40)
    private String provider;

    @Column(name = "form_external_key", nullable = false, length = 200)
    private String formExternalKey;

    @Column(name = "captured_at", nullable = false)
    private OffsetDateTime capturedAt;

    @OneToMany(mappedBy = "capture", cascade = CascadeType.ALL)
    @OrderBy("externalFieldId ASC")
    private List<HumanApplicationAnswerValue> values = new ArrayList<>();

    protected HumanApplicationAnswerCapture() {}

    HumanApplicationAnswerCapture(
            Long applicationId,
            FormObservationSnapshot snapshot,
            PreparationApproval approval,
            Long taskId,
            Long browserSessionId,
            String provider,
            String formExternalKey,
            OffsetDateTime capturedAt) {
        this.applicationId = applicationId;
        this.snapshot = snapshot;
        this.approval = approval;
        humanReviewTaskId = taskId;
        supervisedBrowserSessionId = browserSessionId;
        this.provider = provider;
        this.formExternalKey = formExternalKey;
        this.capturedAt = capturedAt;
    }

    void add(
            ObservedQuestion question,
            String canonicalKey,
            String valueJson,
            String provenance,
            boolean applicationScoped) {
        values.add(
                new HumanApplicationAnswerValue(
                        this, question, canonicalKey, valueJson, provenance, applicationScoped));
    }

    public Long getId() {
        return id;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public Long getSnapshotId() {
        return snapshot.getId();
    }

    public Long getApprovalId() {
        return approval.getId();
    }

    public Long getHumanReviewTaskId() {
        return humanReviewTaskId;
    }

    public Long getSupervisedBrowserSessionId() {
        return supervisedBrowserSessionId;
    }

    public String getProvider() {
        return provider;
    }

    public String getFormExternalKey() {
        return formExternalKey;
    }

    public OffsetDateTime getCapturedAt() {
        return capturedAt;
    }

    public List<HumanApplicationAnswerValue> getValues() {
        return List.copyOf(values);
    }
}

@Entity
@Immutable
@Table(name = "human_application_answer_values")
class HumanApplicationAnswerValue {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "capture_id")
    private HumanApplicationAnswerCapture capture;

    @Column(name = "external_field_id", nullable = false, length = 200)
    private String externalFieldId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "question_fingerprint", nullable = false, length = 64)
    private String questionFingerprint;

    @Column(name = "canonical_key", length = 80)
    private String canonicalKey;

    @Column(name = "control_type", nullable = false, length = 30)
    private String controlType;

    @Column(name = "value_json", nullable = false, columnDefinition = "TEXT")
    private String valueJson;

    @Column(nullable = false, length = 40)
    private String provenance;

    @Column(nullable = false)
    private boolean required;

    @Column(name = "application_scoped", nullable = false)
    private boolean applicationScoped;

    protected HumanApplicationAnswerValue() {}

    HumanApplicationAnswerValue(
            HumanApplicationAnswerCapture capture,
            ObservedQuestion question,
            String canonicalKey,
            String valueJson,
            String provenance,
            boolean applicationScoped) {
        this.capture = capture;
        externalFieldId = question.getExternalQuestionId();
        questionFingerprint = question.getQuestionFingerprint();
        this.canonicalKey = canonicalKey;
        controlType = question.getAnswerType().name();
        this.valueJson = valueJson;
        this.provenance = provenance;
        required = question.isRequired();
        this.applicationScoped = applicationScoped;
    }

    public String getExternalFieldId() {
        return externalFieldId;
    }

    public String getQuestionFingerprint() {
        return questionFingerprint;
    }

    public String getCanonicalKey() {
        return canonicalKey;
    }

    public String getControlType() {
        return controlType;
    }

    public String getValueJson() {
        return valueJson;
    }

    public String getProvenance() {
        return provenance;
    }

    public boolean isRequired() {
        return required;
    }

    public boolean isApplicationScoped() {
        return applicationScoped;
    }
}
