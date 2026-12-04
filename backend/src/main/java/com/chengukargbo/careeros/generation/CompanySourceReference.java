package com.chengukargbo.careeros.generation;

import jakarta.persistence.*;

import org.hibernate.annotations.Immutable;

import java.time.OffsetDateTime;

@Entity
@Immutable
@Table(name = "company_source_references")
public class CompanySourceReference {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private Long applicationId;

    @Column(nullable = false, updatable = false, length = 40)
    private String category;

    @Column(nullable = false, updatable = false, length = 200)
    private String title;

    @Column(name = "factual_text", nullable = false, updatable = false, columnDefinition = "text")
    private String factualText;

    @Column(
            name = "source_identity",
            nullable = false,
            updatable = false,
            columnDefinition = "text")
    private String sourceIdentity;

    @Column(name = "source_fingerprint", nullable = false, updatable = false, length = 64)
    private String sourceFingerprint;

    @Column(name = "observed_at", nullable = false, updatable = false)
    private OffsetDateTime observedAt = OffsetDateTime.now();

    protected CompanySourceReference() {}

    public CompanySourceReference(
            Long applicationId,
            String category,
            String title,
            String factualText,
            String sourceIdentity,
            String fingerprint) {
        this.applicationId = applicationId;
        this.category = category;
        this.title = title;
        this.factualText = factualText;
        this.sourceIdentity = sourceIdentity;
        this.sourceFingerprint = fingerprint;
    }

    public String getCategory() {
        return category;
    }

    public String getTitle() {
        return title;
    }

    public String getFactualText() {
        return factualText;
    }

    public String getSourceIdentity() {
        return sourceIdentity;
    }

    public String getSourceFingerprint() {
        return sourceFingerprint;
    }
}
