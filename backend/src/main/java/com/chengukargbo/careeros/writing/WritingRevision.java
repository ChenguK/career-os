package com.chengukargbo.careeros.writing;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "writing_revisions")
public class WritingRevision {
    public enum Authorship {
        USER,
        AI_ASSISTED,
        AI_GENERATED,
        USER_AUTHORED,
        USER_EDITED,
        AI_GENERATED_USER_EDITED,
        IMPORTED,
        LEGACY_UNKNOWN
    }

    public enum Status {
        DRAFT,
        APPROVED,
        SUPERSEDED
    }

    @Column(name = "generation_evidence_json", columnDefinition = "text", updatable = false)
    private String generationEvidenceJson;

    public void captureGenerationEvidence(String value) {
        if (generationEvidenceJson != null) {
            throw new IllegalStateException("Generation evidence is immutable");
        }
        generationEvidenceJson = value;
    }

    public String getGenerationEvidenceJson() {
        return generationEvidenceJson;
    }

    public OffsetDateTime getApprovedAt() {
        return approvedAt;
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "writing_content_id")
    private WritingContent writingContent;

    @Column(name = "revision_number", nullable = false)
    private int number;

    @Column(name = "parent_revision_id")
    private Long parentId;

    @Column(name = "source_sample_id")
    private Long sourceSampleId;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Authorship authorship;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "approved_at")
    private OffsetDateTime approvedAt;

    protected WritingRevision() {}

    public WritingRevision(
            WritingContent owner,
            int number,
            Long parent,
            Long sample,
            String content,
            Authorship authorship) {
        writingContent = owner;
        this.number = number;
        parentId = parent;
        sourceSampleId = sample;
        this.content = content;
        this.authorship = authorship;
        status = Status.DRAFT;
        createdAt = OffsetDateTime.now();
    }

    public void approve() {
        status = Status.APPROVED;
        approvedAt = OffsetDateTime.now();
    }

    public void supersede() {
        status = Status.SUPERSEDED;
    }

    public Long getId() {
        return id;
    }

    public Long getParentId() {
        return parentId;
    }

    public WritingContent getWritingContent() {
        return writingContent;
    }

    public int getNumber() {
        return number;
    }

    public String getContent() {
        return content;
    }

    public Authorship getAuthorship() {
        return authorship;
    }

    public Status getStatus() {
        return status;
    }

    public Long getSourceSampleId() {
        return sourceSampleId;
    }
}
