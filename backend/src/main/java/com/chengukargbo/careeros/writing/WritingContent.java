package com.chengukargbo.careeros.writing;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "writing_contents")
public class WritingContent {
    public enum AiPolicy {
        AI_ALLOWED,
        AI_PROHIBITED,
        AI_POLICY_UNKNOWN
    }

    public enum RequestType {
        STANDARD_COVER_LETTER,
        SHORT_NOTE,
        CUSTOM_PROMPT,
        PERSONAL_NARRATIVE,
        TECHNICAL_RESPONSE,
        COMPANY_VALUES,
        OTHER
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Column(name = "human_review_task_id")
    private Long taskId;

    @Column(name = "requirement_id", nullable = false, length = 500)
    private String requirementId;

    @Column(nullable = false, length = 500)
    private String title;

    @Column(name = "employer_instruction", nullable = false, columnDefinition = "text")
    private String instruction;

    @Enumerated(EnumType.STRING)
    @Column(name = "ai_policy", nullable = false, length = 30)
    private AiPolicy aiPolicy;

    @Enumerated(EnumType.STRING)
    @Column(name = "request_type", nullable = false, length = 40)
    private RequestType requestType;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected WritingContent() {}

    public WritingContent(
            Long app,
            Long task,
            String requirement,
            String title,
            String instruction,
            AiPolicy policy,
            RequestType type) {
        applicationId = app;
        taskId = task;
        requirementId = requirement;
        this.title = title;
        this.instruction = instruction;
        aiPolicy = policy;
        requestType = type;
        createdAt = updatedAt = OffsetDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public Long getApplicationId() {
        return applicationId;
    }

    public Long getTaskId() {
        return taskId;
    }

    public String getRequirementId() {
        return requirementId;
    }

    public String getTitle() {
        return title;
    }

    public String getInstruction() {
        return instruction;
    }

    public AiPolicy getAiPolicy() {
        return aiPolicy;
    }

    public RequestType getRequestType() {
        return requestType;
    }
}
