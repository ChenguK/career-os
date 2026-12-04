package com.chengukargbo.careeros.narratives;

import com.chengukargbo.careeros.applications.Application;
import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.*;
import com.chengukargbo.careeros.narratives.NarrativeEnums.ResponseStatus;
import com.chengukargbo.careeros.narratives.NarrativeEnums.SemanticCategory;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "generated_application_responses")
public class GeneratedApplicationResponse {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private Application application;

    @Column(name = "external_control_id", nullable = false, length = 500)
    private String externalControlId;

    @Column(name = "prompt_text", nullable = false, columnDefinition = "TEXT")
    private String promptText;

    @Column(name = "provider_required", nullable = false)
    private boolean providerRequired;

    @Column(name = "policy_required", nullable = false)
    private boolean policyRequired;

    @Enumerated(EnumType.STRING)
    @Column(name = "semantic_category", nullable = false, length = 50)
    private SemanticCategory semanticCategory;

    @Column(name = "classification_confidence", nullable = false)
    private double classificationConfidence;

    @Column(name = "job_description_hash", nullable = false, length = 64)
    private String jobDescriptionHash;

    @Column(name = "resume_authority_hash", nullable = false, length = 64)
    private String resumeAuthorityHash;

    @Column(name = "profile_authority_hash", nullable = false, length = 64)
    private String profileAuthorityHash;

    @Column(name = "instructions_hash", nullable = false, length = 64)
    private String instructionsHash;

    @Column(name = "generated_text", nullable = false, columnDefinition = "TEXT")
    private String generatedText;

    @Enumerated(EnumType.STRING)
    @Column(name = "question_intent", nullable = false, length = 50)
    private QuestionIntent questionIntent;

    @Enumerated(EnumType.STRING)
    @Column(name = "answer_provenance", nullable = false, length = 40)
    private AnswerProvenance answerProvenance;

    @Enumerated(EnumType.STRING)
    @Column(name = "employer_writing_policy", nullable = false, length = 40)
    private EmployerWritingPolicy employerWritingPolicy;

    @Enumerated(EnumType.STRING)
    @Column(name = "response_readiness", nullable = false, length = 50)
    private ResponseReadiness responseReadiness;

    @Column(name = "policy_evidence_hash", length = 64)
    private String policyEvidenceHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ResponseStatus status;

    @Column(name = "generated_at", nullable = false)
    private OffsetDateTime generatedAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected GeneratedApplicationResponse() {}

    public GeneratedApplicationResponse(
            Application application,
            String externalControlId,
            String promptText,
            boolean providerRequired,
            boolean policyRequired,
            SemanticCategory semanticCategory,
            double confidence,
            String jobHash,
            String resumeHash,
            String profileHash,
            String instructionsHash,
            String text) {
        this(
                application,
                externalControlId,
                promptText,
                providerRequired,
                policyRequired,
                semanticCategory,
                confidence,
                jobHash,
                resumeHash,
                profileHash,
                instructionsHash,
                text,
                QuestionIntent.UNKNOWN,
                AnswerProvenance.AI_GENERATED,
                EmployerWritingPolicy.UNKNOWN,
                ResponseReadiness.AI_RESPONSE_AWAITING_APPROVAL,
                null);
    }

    public GeneratedApplicationResponse(
            Application application,
            String externalControlId,
            String promptText,
            boolean providerRequired,
            boolean policyRequired,
            SemanticCategory semanticCategory,
            double confidence,
            String jobHash,
            String resumeHash,
            String profileHash,
            String instructionsHash,
            String text,
            QuestionIntent intent,
            AnswerProvenance provenance,
            EmployerWritingPolicy writingPolicy,
            ResponseReadiness readiness,
            String policyEvidenceHash) {
        this.application = application;
        this.externalControlId = externalControlId;
        this.promptText = promptText;
        this.providerRequired = providerRequired;
        this.policyRequired = policyRequired;
        this.semanticCategory = semanticCategory;
        this.classificationConfidence = confidence;
        this.jobDescriptionHash = jobHash;
        this.resumeAuthorityHash = resumeHash;
        this.profileAuthorityHash = profileHash;
        this.instructionsHash = instructionsHash;
        this.generatedText = text;
        questionIntent = intent;
        answerProvenance = provenance;
        employerWritingPolicy = writingPolicy;
        responseReadiness = readiness;
        this.policyEvidenceHash = policyEvidenceHash;
        this.status = ResponseStatus.DRAFT;
        this.generatedAt = this.updatedAt = OffsetDateTime.now();
    }

    public void reviseAsUser(String text) {
        generatedText = text;
        status = ResponseStatus.REVISED;
        answerProvenance = AnswerProvenance.USER_AUTHORED;
        responseReadiness = ResponseReadiness.USER_AUTHORED_AWAITING_APPROVAL;
        updatedAt = OffsetDateTime.now();
    }

    public void approve() {
        status = ResponseStatus.APPROVED;
        responseReadiness = ResponseReadiness.APPROVED;
        updatedAt = OffsetDateTime.now();
    }

    public void reject() {
        status = ResponseStatus.REJECTED;
        updatedAt = OffsetDateTime.now();
    }

    public void stale() {
        status = ResponseStatus.STALE;
        updatedAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Application getApplication() {
        return application;
    }

    public String getExternalControlId() {
        return externalControlId;
    }

    public String getPromptText() {
        return promptText;
    }

    public boolean isProviderRequired() {
        return providerRequired;
    }

    public boolean isPolicyRequired() {
        return policyRequired;
    }

    public SemanticCategory getSemanticCategory() {
        return semanticCategory;
    }

    public double getClassificationConfidence() {
        return classificationConfidence;
    }

    public String getJobDescriptionHash() {
        return jobDescriptionHash;
    }

    public String getResumeAuthorityHash() {
        return resumeAuthorityHash;
    }

    public String getProfileAuthorityHash() {
        return profileAuthorityHash;
    }

    public String getInstructionsHash() {
        return instructionsHash;
    }

    public String getGeneratedText() {
        return generatedText;
    }

    public ResponseStatus getStatus() {
        return status;
    }

    public QuestionIntent getQuestionIntent() {
        return questionIntent;
    }

    public AnswerProvenance getAnswerProvenance() {
        return answerProvenance;
    }

    public EmployerWritingPolicy getEmployerWritingPolicy() {
        return employerWritingPolicy;
    }

    public ResponseReadiness getResponseReadiness() {
        return responseReadiness;
    }

    public String getPolicyEvidenceHash() {
        return policyEvidenceHash;
    }

    public OffsetDateTime getGeneratedAt() {
        return generatedAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}
