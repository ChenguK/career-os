package com.chengukargbo.careeros.narratives;

import com.chengukargbo.careeros.narratives.ApplicationWritingSemantics.EmployerWritingPolicy;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

/** Bounded evidence only: the instruction body is interpreted transiently and only its digest is retained. */
@Entity
@Table(name = "application_writing_policy_evidence")
class ApplicationWritingPolicyEvidence {
    enum Scope {
        APPLICATION,
        QUESTION
    }

    enum Source {
        APPLICATION_NOTICE,
        QUESTION_INSTRUCTION,
        EMPLOYER_TERMS,
        USER_CONFIRMED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "application_id", nullable = false)
    private Long applicationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Scope scope;

    @Column(name = "external_control_id", length = 500)
    private String externalControlId;

    @Enumerated(EnumType.STRING)
    @Column(name = "writing_policy", nullable = false, length = 40)
    private EmployerWritingPolicy policy;

    @Column(name = "evidence_hash", nullable = false, length = 64)
    private String evidenceHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "evidence_source", nullable = false, length = 40)
    private Source source;

    @Column(name = "observed_at", nullable = false)
    private OffsetDateTime observedAt;

    protected ApplicationWritingPolicyEvidence() {}

    ApplicationWritingPolicyEvidence(
            Long applicationId,
            Scope scope,
            String externalControlId,
            EmployerWritingPolicy policy,
            String hash,
            Source source) {
        this.applicationId = applicationId;
        this.scope = scope;
        this.externalControlId = externalControlId;
        this.policy = policy;
        evidenceHash = hash;
        this.source = source;
        observedAt = OffsetDateTime.now();
    }

    Long getApplicationId() {
        return applicationId;
    }

    Scope getScope() {
        return scope;
    }

    String getExternalControlId() {
        return externalControlId;
    }

    EmployerWritingPolicy getPolicy() {
        return policy;
    }

    String getEvidenceHash() {
        return evidenceHash;
    }

    Source getSource() {
        return source;
    }
}
