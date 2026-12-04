package com.chengukargbo.careeros.preparation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;
import java.util.*;

@Entity
@Immutable
@Table(name = "form_observation_snapshots")
public class FormObservationSnapshot {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "form_target_id", nullable = false)
    private ApplicationFormTarget formTarget;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "preparation_session_id")
    private ApplicationPreparationSession preparationSession;

    @Column(name = "sequence_number", nullable = false)
    private int sequenceNumber;

    @Column(name = "snapshot_fingerprint", nullable = false, length = 64)
    private String snapshotFingerprint;

    @Column(name = "observed_at", nullable = false)
    private OffsetDateTime observedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "custom_contract_json", columnDefinition = "text")
    private String customContractJson;

    @OneToMany(mappedBy = "snapshot", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("displayOrder ASC, externalQuestionId ASC")
    private List<ObservedQuestion> questions = new ArrayList<>();

    @OneToMany(mappedBy = "snapshot", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("displayOrder ASC, externalFieldId ASC")
    private List<ObservedMaterialRequirement> materialRequirements = new ArrayList<>();

    protected FormObservationSnapshot() {}

    FormObservationSnapshot(
            ApplicationFormTarget target,
            ApplicationPreparationSession preparationSession,
            int sequenceNumber,
            String fingerprint) {
        formTarget = target;
        this.preparationSession = preparationSession;
        this.sequenceNumber = sequenceNumber;
        snapshotFingerprint = fingerprint;
        observedAt = createdAt = OffsetDateTime.now();
    }

    // Reuse saved observation evidence; this is not a new employer inspection.
    FormObservationSnapshot copyForRetry(ApplicationPreparationSession session, int sequence) {
        var copy = new FormObservationSnapshot(formTarget, session, sequence, snapshotFingerprint);
        copy.observedAt = observedAt;
        copy.customContractJson = customContractJson;
        for (var question : questions) {
            var q =
                    new ObservedQuestion(
                            copy,
                            question.getExternalQuestionId(),
                            question.getQuestionText(),
                            question.getAnswerType(),
                            question.isRequired(),
                            question.getPageKey(),
                            question.isActive(),
                            question.getDisplayOrder(),
                            question.getQuestionFingerprint());
            q.context(question.getContext());
            for (var option : question.getOptions()) {
                q.add(
                        new ObservedOption(
                                q,
                                option.getExternalOptionId(),
                                option.getOptionValue(),
                                option.getOptionLabel(),
                                option.getDisplayOrder(),
                                option.isActive()));
            }
            copy.add(q);
        }
        for (var m : materialRequirements) {
            copy.add(
                    new ObservedMaterialRequirement(
                            copy,
                            m.getExternalFieldId(),
                            m.getMaterialType(),
                            m.getFieldLabel(),
                            m.isRequired(),
                            m.getAcceptTypes(),
                            m.getDisplayOrder(),
                            m.getPageKey()));
        }
        return copy;
    }

    void add(ObservedQuestion question) {
        questions.add(question);
    }

    void customContract(String json) {
        customContractJson = json;
    }

    public String getCustomContractJson() {
        return customContractJson;
    }

    void add(ObservedMaterialRequirement requirement) {
        materialRequirements.add(requirement);
    }

    public Long getId() {
        return id;
    }

    public ApplicationFormTarget getFormTarget() {
        return formTarget;
    }

    public ApplicationPreparationSession getPreparationSession() {
        return preparationSession;
    }

    public int getSequenceNumber() {
        return sequenceNumber;
    }

    public String getSnapshotFingerprint() {
        return snapshotFingerprint;
    }

    public OffsetDateTime getObservedAt() {
        return observedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public List<ObservedQuestion> getQuestions() {
        return List.copyOf(questions);
    }

    public List<ObservedMaterialRequirement> getMaterialRequirements() {
        return List.copyOf(materialRequirements);
    }
}
